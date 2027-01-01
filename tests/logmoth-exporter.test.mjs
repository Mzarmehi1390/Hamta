// Offline test for the isolated Logmoth exporter example.
// Uses an in-memory fake transport and synthetic inputs only.
import test from 'node:test'
import assert from 'node:assert/strict'
import { createLogmothExporter, LOGMOTH_BATCH_PATH } from '../tools/logmoth/logmoth-exporter.mjs'

const TEST_KEY = 'lm_test_synthetic_key'
const TEST_ORIGIN = 'https://demo.logmoth.sh'

test('batches two correlated events, retries 429 with identical bytes, and strips sensitive fields', async () => {
  const calls = []
  const responses = [
    { status: 429, headers: { 'retry-after': '0' }, text: '' },
    { status: 200, headers: {}, text: JSON.stringify({ accepted: 2, events: [{}, {}] }) },
  ]
  const transport = async (url, init) => {
    calls.push({ url, init })
    return responses.shift() ?? { status: 500, headers: {}, text: '' }
  }
  const drops = []
  const exporter = createLogmothExporter({
    env: { LOGMOTH_INSTANCE_URL: TEST_ORIGIN, LOGMOTH_INGEST_KEY: TEST_KEY },
    transport,
    onDrop: (info) => drops.push(info),
    flushIntervalMs: 60000,
    retryBaseDelayMs: 1,
    clock: () => new Date('2026-12-18T00:00:00.000Z'),
  })

  assert.equal(exporter.enabled, true)
  const common = {
    service: 'hamta-sample-server',
    requestId: 'req-sample-001',
    body: 'sensitive-body',
    headers: { authorization: 'Bearer sensitive-header' },
    email: 'person@example.test',
    message: 'private message text',
    token: 'sensitive-token',
  }
  assert.equal(exporter.enqueue({ ...common, level: 'error', status: 503, errorType: 'upstream_timeout' }), true)
  assert.equal(exporter.enqueue({ ...common, level: 'info', status: 200 }), true)

  await exporter.close()

  assert.equal(calls.length, 2)
  for (const call of calls) {
    const url = new URL(call.url)
    assert.equal(url.origin, TEST_ORIGIN)
    assert.equal(url.pathname, LOGMOTH_BATCH_PATH)
    assert.equal(url.pathname, '/v1/ns/app_logs/events:batch')
    assert.equal(call.init.method, 'POST')
    assert.equal(call.init.headers.authorization, `Bearer ${TEST_KEY}`)
    assert.equal(call.init.headers['content-type'], 'application/x-ndjson')
  }

  // Identical bytes and idempotency keys on the 429 and the retry.
  assert.equal(calls[0].init.body, calls[1].init.body)

  const lines = calls[0].init.body.split('\n')
  assert.equal(lines.length, 2)
  const events = lines.map((line) => JSON.parse(line))
  for (const event of events) {
    assert.deepEqual(Object.keys(event).sort(), ['attrs', 'idempotency_key', 'ts'])
    assert.match(event.ts, /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z$/)
    assert.equal(typeof event.idempotency_key, 'string')
    assert.ok(event.idempotency_key.length > 0)
    assert.equal(event.attrs.request_id, 'req-sample-001')
    assert.equal(event.attrs.service, 'hamta-sample-server')
    for (const key of Object.keys(event.attrs)) {
      assert.ok(['service', 'request_id', 'level', 'status', 'error_type'].includes(key))
    }
    assert.ok(Buffer.byteLength(JSON.stringify(event), 'utf8') < 4096)
  }
  assert.notEqual(events[0].idempotency_key, events[1].idempotency_key)
  assert.equal(events[0].attrs.status, 503)
  assert.equal(events[0].attrs.error_type, 'upstream_timeout')
  assert.equal(events[1].attrs.status, 200)
  assert.equal(events[1].attrs.error_type, undefined)
  assert.equal(events[0].attrs.level, 'error')
  assert.equal(events[1].attrs.level, 'info')

  const rawBody = calls[0].init.body
  for (const leaked of [
    'sensitive-body',
    'sensitive-header',
    'person@example.test',
    'private message text',
    'sensitive-token',
    'authorization',
    'headers',
    'email',
  ]) {
    assert.equal(rawBody.includes(leaked), false, `unexpected field leaked: ${leaked}`)
  }

  assert.deepEqual(drops, [])
  assert.equal(exporter.stats.delivered, 2)
  assert.equal(exporter.stats.dropped, 0)
})

test('missing or invalid configuration stays disabled and sends nothing', async () => {
  const cases = [
    {},
    { LOGMOTH_INSTANCE_URL: TEST_ORIGIN },
    { LOGMOTH_INGEST_KEY: TEST_KEY },
    { LOGMOTH_INSTANCE_URL: 'http://demo.logmoth.sh', LOGMOTH_INGEST_KEY: TEST_KEY },
    { LOGMOTH_INSTANCE_URL: 'https://logmoth.sh.attacker.test', LOGMOTH_INGEST_KEY: TEST_KEY },
    { LOGMOTH_INSTANCE_URL: 'https://user:pass@demo.logmoth.sh', LOGMOTH_INGEST_KEY: TEST_KEY },
  ]
  for (const env of cases) {
    let calls = 0
    const exporter = createLogmothExporter({
      env,
      transport: async () => {
        calls += 1
        return { status: 200, headers: {}, text: '{"accepted":1,"events":[{}]}' }
      },
      flushIntervalMs: 60000,
    })
    assert.equal(exporter.enabled, false)
    assert.equal(
      exporter.enqueue({ service: 'hamta-sample-server', requestId: 'req-sample-002', level: 'info' }),
      false,
    )
    await exporter.close()
    assert.equal(calls, 0)
  }
})

test('rejects malformed partial reply and redirects, surfacing drops without retrying', async () => {
  const drops = []
  let calls = 0
  const exporter = createLogmothExporter({
    env: { LOGMOTH_INSTANCE_URL: TEST_ORIGIN, LOGMOTH_INGEST_KEY: TEST_KEY },
    transport: async () => {
      calls += 1
      return {
        status: 200,
        headers: {},
        text: JSON.stringify({ accepted: 1, events: [{}] }),
      }
    },
    onDrop: (info) => drops.push(info),
    flushIntervalMs: 60000,
  })
  exporter.enqueue({ service: 'hamta-sample-server', requestId: 'req-sample-003', level: 'warn' })
  exporter.enqueue({ service: 'hamta-sample-server', requestId: 'req-sample-003', level: 'warn' })
  await exporter.close()
  assert.equal(calls, 1)
  assert.deepEqual(drops, [{ count: 2, reason: 'malformed_response', status: 200 }])
  assert.equal(exporter.stats.delivered, 0)
  assert.equal(exporter.stats.dropped, 2)

  let redirectCalls = 0
  const redirectDrops = []
  const redirecting = createLogmothExporter({
    env: { LOGMOTH_INSTANCE_URL: TEST_ORIGIN, LOGMOTH_INGEST_KEY: TEST_KEY },
    transport: async () => {
      redirectCalls += 1
      return { status: 302, headers: { location: 'https://elsewhere.test' }, text: '' }
    },
    onDrop: (info) => redirectDrops.push(info),
    flushIntervalMs: 60000,
  })
  redirecting.enqueue({ service: 'hamta-sample-server', requestId: 'req-sample-004', level: 'info' })
  await redirecting.close()
  assert.equal(redirectCalls, 1)
  assert.deepEqual(redirectDrops, [{ count: 1, reason: 'redirect', status: 302 }])
})
