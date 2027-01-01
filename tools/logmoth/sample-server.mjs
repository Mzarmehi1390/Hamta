#!/usr/bin/env node
// Isolated server-side example for this client-only Android project.
// Offline example with synthetic requests; no app dependencies.
// Try: curl -H 'x-request-id: sample-req-001' http://127.0.0.1:8787/health
import http from 'node:http'
import { randomUUID } from 'node:crypto'
import { createLogmothExporter } from './logmoth-exporter.mjs'

const port = Number(process.env.PORT || 8787)

const exporter = createLogmothExporter({
  // Surfaces dropped batches without logging back into the exporter.
  onDrop: ({ count, reason, status }) => {
    console.error(
      JSON.stringify({ event: 'logmoth_drop', count, reason, status: status ?? null }),
    )
  },
})

// Existing logging path, kept unchanged.
function logRequest({ requestId, status, durationMs }) {
  console.log(
    JSON.stringify({
      ts: new Date().toISOString(),
      request_id: requestId,
      status,
      duration_ms: durationMs,
    }),
  )
}

const server = http.createServer((req, res) => {
  const startedAt = Date.now()
  const incomingId = req.headers['x-request-id']
  const requestId =
    typeof incomingId === 'string' && incomingId.trim() !== ''
      ? incomingId.trim().slice(0, 128)
      : randomUUID()

  const path = new URL(req.url ?? '/', 'http://127.0.0.1').pathname
  let status = 404
  let errorType = 'not_found'
  if (req.method === 'GET' && path === '/health') {
    status = 200
    errorType = null
  }
  const durationMs = Date.now() - startedAt

  res.writeHead(status, { 'content-type': 'application/json', 'x-request-id': requestId })
  res.end(JSON.stringify({ ok: status === 200, request_id: requestId }))

  logRequest({ requestId, status, durationMs })

  // Opt-in export: allowlisted fields only. Bodies, headers and raw messages stay out.
  exporter.enqueue({
    service: 'hamta-sample-server',
    requestId,
    level: status >= 500 ? 'error' : status >= 400 ? 'warn' : 'info',
    status,
    errorType,
  })
})

server.listen(port, '127.0.0.1', () => {
  console.log(`sample server listening on http://127.0.0.1:${port}`)
})

async function shutdown() {
  server.close()
  await exporter.close()
  process.exit(0)
}

process.on('SIGINT', shutdown)
process.on('SIGTERM', shutdown)
