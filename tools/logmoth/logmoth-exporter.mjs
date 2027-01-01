// Server-side Logmoth exporter for the isolated example server.
// Uses stdlib only. Read env at runtime; never log or expose the ingest key.
import { randomUUID } from 'node:crypto'
import { Buffer } from 'node:buffer'

export const LOGMOTH_BATCH_PATH = '/v1/ns/app_logs/events:batch'

const MAX_ATTR_STRING_BYTES = 256
const DEFAULT_BATCH_SIZE = 20
const DEFAULT_FLUSH_INTERVAL_MS = 2000
const DEFAULT_MAX_QUEUE = 200
const DEFAULT_TIMEOUT_MS = 5000
const DEFAULT_MAX_ATTEMPTS = 4
const DEFAULT_RETRY_BASE_MS = 250
const DEFAULT_RETRY_MAX_MS = 2000
const DEFAULT_MAX_RETRY_AFTER_MS = 30000

/** Validate an HTTPS instance origin under logmoth.sh. */
export function validateInstanceUrl(value) {
  if (typeof value !== 'string' || value.trim() === '') return null
  let url
  try {
    url = new URL(value.trim())
  } catch {
    return null
  }
  if (url.protocol !== 'https:') return null
  if (url.username !== '' || url.password !== '') return null
  const host = url.hostname.toLowerCase()
  if (host !== 'logmoth.sh' && !host.endsWith('.logmoth.sh')) return null
  if (url.pathname !== '/' && url.pathname !== '') return null
  if (url.search !== '' || url.hash !== '') return null
  if (url.port !== '' && url.port !== '443') return null
  return url.origin
}

function limitString(value) {
  if (typeof value !== 'string') return null
  const trimmed = value.trim()
  if (trimmed === '') return null
  if (Buffer.byteLength(trimmed, 'utf8') <= MAX_ATTR_STRING_BYTES) return trimmed
  let bytes = 0
  let out = ''
  for (const ch of trimmed) {
    const size = Buffer.byteLength(ch, 'utf8')
    if (bytes + size > MAX_ATTR_STRING_BYTES) break
    out += ch
    bytes += size
  }
  return out
}

function buildEvent(entry, ts, idempotencyKey) {
  if (!entry || typeof entry !== 'object') return null
  const service = limitString(entry.service)
  const requestId = limitString(entry.requestId)
  const level = limitString(entry.level)?.toLowerCase() ?? null
  if (!service || !requestId || !level) return null

  // Allowlist only: ignore bodies, headers, messages, personal data and secrets.
  const attrs = { service, request_id: requestId, level }
  if (Number.isInteger(entry.status) && entry.status >= 100 && entry.status <= 599) {
    attrs.status = entry.status
  }
  const errorType = limitString(entry.errorType)?.toLowerCase()
  if (errorType) attrs.error_type = errorType

  return { ts, idempotency_key: idempotencyKey, attrs }
}

function getHeader(headers, name) {
  if (!headers) return null
  if (typeof headers.get === 'function') return headers.get(name)
  if (typeof headers === 'object') {
    for (const key of Object.keys(headers)) {
      if (key.toLowerCase() === name) return headers[key]
    }
  }
  return null
}

function parseRetryAfterMs(value) {
  if (typeof value !== 'string' && typeof value !== 'number') return null
  const raw = String(value).trim()
  if (raw === '') return null
  if (/^\d+$/.test(raw)) return Number(raw) * 1000
  const dateMs = Date.parse(raw)
  if (Number.isNaN(dateMs)) return null
  return Math.max(0, dateMs - Date.now())
}

function defaultTransport(url, init) {
  return fetch(url, init).then(async (response) => ({
    status: response.status,
    headers: response.headers,
    text: await response.text(),
  }))
}

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))

export function createLogmothExporter(options = {}) {
  const env = options.env ?? process.env
  const transport = options.transport ?? defaultTransport
  const batchSize = options.batchSize ?? DEFAULT_BATCH_SIZE
  const flushIntervalMs = options.flushIntervalMs ?? DEFAULT_FLUSH_INTERVAL_MS
  const maxQueue = options.maxQueue ?? DEFAULT_MAX_QUEUE
  const timeoutMs = options.timeoutMs ?? DEFAULT_TIMEOUT_MS
  const maxAttempts = options.maxAttempts ?? DEFAULT_MAX_ATTEMPTS
  const retryBaseDelayMs = options.retryBaseDelayMs ?? DEFAULT_RETRY_BASE_MS
  const retryMaxDelayMs = options.retryMaxDelayMs ?? DEFAULT_RETRY_MAX_MS
  const maxRetryAfterMs = options.maxRetryAfterMs ?? DEFAULT_MAX_RETRY_AFTER_MS
  const clock = options.clock ?? (() => new Date())
  const onDrop = typeof options.onDrop === 'function' ? options.onDrop : null

  const instanceOrigin = validateInstanceUrl(env.LOGMOTH_INSTANCE_URL)
  const ingestKey = typeof env.LOGMOTH_INGEST_KEY === 'string' ? env.LOGMOTH_INGEST_KEY.trim() : ''
  const enabled = instanceOrigin !== null && ingestKey !== ''

  const stats = { enqueued: 0, delivered: 0, dropped: 0 }

  if (!enabled) {
    const disabledResult = { delivered: 0, dropped: 0 }
    return {
      enabled: false,
      enqueue: () => false,
      flush: async () => disabledResult,
      close: async () => disabledResult,
      stats,
    }
  }

  const endpoint = `${instanceOrigin}${LOGMOTH_BATCH_PATH}`
  const queue = []
  let closed = false
  let flushChain = Promise.resolve()
  let timer = null

  function reportDrop(count, reason, status) {
    stats.dropped += count
    if (!onDrop) return
    try {
      onDrop({ count, reason, status: status ?? null })
    } catch {
      // Never log recursively from the drop handler.
    }
  }

  async function deliverBatch(events) {
    const body = events.map((event) => JSON.stringify(event)).join('\n')
    const headers = {
      authorization: `Bearer ${ingestKey}`,
      'content-type': 'application/x-ndjson',
      accept: 'application/json',
    }

    for (let attempt = 1; attempt <= maxAttempts; attempt += 1) {
      let response = null
      try {
        response = await transport(endpoint, {
          method: 'POST',
          headers,
          body,
          redirect: 'manual',
          signal: AbortSignal.timeout(timeoutMs),
        })
      } catch {
        response = null
      }

      if (response && response.status === 200) {
        let parsed = null
        try {
          parsed = typeof response.text === 'string' ? JSON.parse(response.text) : response.text
        } catch {
          parsed = null
        }
        const valid =
          parsed &&
          typeof parsed === 'object' &&
          parsed.accepted === events.length &&
          Array.isArray(parsed.events) &&
          parsed.events.length === events.length
        if (valid) {
          stats.delivered += events.length
          return { delivered: events.length, dropped: 0 }
        }
        reportDrop(events.length, 'malformed_response', response.status)
        return { delivered: 0, dropped: events.length }
      }

      const status = response ? response.status : null
      if (status !== null && status >= 300 && status < 400) {
        reportDrop(events.length, 'redirect', status)
        return { delivered: 0, dropped: events.length }
      }

      const transient = status === null || status === 429 || status >= 500
      if (!transient) {
        reportDrop(events.length, 'rejected', status)
        return { delivered: 0, dropped: events.length }
      }

      if (attempt >= maxAttempts) {
        reportDrop(events.length, 'retries_exhausted', status)
        return { delivered: 0, dropped: events.length }
      }

      const retryAfterMs = response ? parseRetryAfterMs(getHeader(response.headers, 'retry-after')) : null
      const backoffMs = Math.min(retryBaseDelayMs * 2 ** (attempt - 1), retryMaxDelayMs)
      const delayMs = retryAfterMs !== null ? Math.min(retryAfterMs, maxRetryAfterMs) : backoffMs
      if (delayMs > 0) await sleep(delayMs)
    }

    reportDrop(events.length, 'retries_exhausted', null)
    return { delivered: 0, dropped: events.length }
  }

  function flush() {
    const run = flushChain.then(async () => {
      let delivered = 0
      let dropped = 0
      while (queue.length > 0) {
        const events = queue.splice(0, batchSize)
        const result = await deliverBatch(events)
        delivered += result.delivered
        dropped += result.dropped
      }
      return { delivered, dropped }
    })
    flushChain = run.then(
      () => undefined,
      () => undefined,
    )
    return run
  }

  function scheduleFlush(delayMs) {
    if (closed || queue.length === 0) return
    const handle = setTimeout(() => {
      void flush()
    }, delayMs)
    if (typeof handle.unref === 'function') handle.unref()
  }

  if (flushIntervalMs > 0) {
    timer = setInterval(() => {
      if (queue.length > 0) void flush()
    }, flushIntervalMs)
    if (typeof timer.unref === 'function') timer.unref()
  }

  return {
    enabled: true,
    endpoint,
    stats,
    enqueue(entry) {
      if (closed) return false
      if (queue.length >= maxQueue) {
        reportDrop(1, 'queue_full', null)
        return false
      }
      let now
      try {
        now = clock()
      } catch {
        return false
      }
      const ts = now instanceof Date ? now.toISOString() : new Date(now).toISOString()
      const event = buildEvent(entry, ts, randomUUID())
      if (!event) return false

      queue.push(event)
      stats.enqueued += 1
      if (queue.length >= batchSize) {
        scheduleFlush(0)
      }
      return true
    },
    flush,
    async close() {
      if (closed) return { delivered: 0, dropped: 0 }
      closed = true
      if (timer) clearInterval(timer)
      return flush()
    },
  }
}
