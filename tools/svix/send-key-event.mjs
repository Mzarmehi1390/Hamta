#!/usr/bin/env node
// Sends one synthetic Hamta key event through Svix to verify the configuration.
// Reads SVIX_API_KEY from the environment. Never prints the key.
import { createSvixWebhookDispatcher, HAMTA_WEBHOOK_EVENTS } from './svix-webhook-dispatcher.mjs'

const dispatcher = createSvixWebhookDispatcher()
if (!dispatcher.enabled) {
  console.error('SVIX_API_KEY is not set. Add it to the environment and run again.')
  process.exit(1)
}

const customerId = process.argv[2]?.trim() || 'hamta-sample-customer'

try {
  const result = await dispatcher.send({
    customerId,
    eventType: HAMTA_WEBHOOK_EVENTS.MESSAGE_DELIVERED,
    payload: {
      messageId: 'sample-message-001',
      conversationId: 'sample-conversation',
      transport: 'ble',
      deliveredAt: new Date().toISOString(),
    },
  })
  console.log(JSON.stringify(result))
} catch (error) {
  console.error(
    JSON.stringify({
      sent: false,
      error: 'svix_request_failed',
      status: error?.statusCode ?? error?.status ?? null,
    }),
  )
  process.exit(1)
}
