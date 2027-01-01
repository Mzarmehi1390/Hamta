// Offline test for the server-side Svix dispatcher using a fake Svix client.
import test from 'node:test'
import assert from 'node:assert/strict'
import { createSvixWebhookDispatcher, HAMTA_WEBHOOK_EVENTS } from '../tools/svix/svix-webhook-dispatcher.mjs'

test('creates an application-aware Svix message with a metadata-only payload', async () => {
  const calls = []
  const client = {
    message: {
      async create(appId, message) {
        calls.push({ appId, message })
        return { id: 'msg_test_001', eventId: message.eventId, eventType: message.eventType }
      },
    },
  }
  const dispatcher = createSvixWebhookDispatcher({ client })
  assert.equal(dispatcher.enabled, true)

  const result = await dispatcher.send({
    customerId: 'customer-42',
    eventType: HAMTA_WEBHOOK_EVENTS.PEER_VERIFIED,
    eventId: 'evt-test-001',
    payload: { peerId: 'peer-7', verifiedAt: '2026-12-18T00:00:00.000Z' },
  })

  assert.deepEqual(result, {
    sent: true,
    messageId: 'msg_test_001',
    eventId: 'evt-test-001',
    eventType: 'hamta.peer.verified',
  })
  assert.equal(calls.length, 1)
  assert.equal(calls[0].appId, 'customer-42')
  assert.deepEqual(calls[0].message, {
    eventType: 'hamta.peer.verified',
    eventId: 'evt-test-001',
    payload: {
      peerId: 'peer-7',
      verifiedAt: '2026-12-18T00:00:00.000Z',
      type: 'hamta.peer.verified',
    },
    application: { name: 'Hamta customer customer-42', uid: 'customer-42' },
  })
})

test('stays disabled without SVIX_API_KEY and rejects invalid event input', async () => {
  const disabled = createSvixWebhookDispatcher({ env: {} })
  assert.equal(disabled.enabled, false)
  assert.deepEqual(await disabled.send({ customerId: 'customer-42' }), {
    sent: false,
    reason: 'svix_not_configured',
  })

  const client = { message: { async create() { throw new Error('must not be called') } } }
  const dispatcher = createSvixWebhookDispatcher({ client })
  await assert.rejects(
    () => dispatcher.send({ customerId: 'customer-42', eventType: 'hamta.message.delivered', payload: null }),
    /payload must be an object/,
  )
  await assert.rejects(
    () =>
      dispatcher.send({
        customerId: 'customer-42',
        eventType: 'hamta.message.delivered',
        payload: {},
        eventId: 'bad.id',
      }),
    /without dots/,
  )
})
