// Server-side Svix dispatcher for Hamta key events.
// Reads SVIX_API_KEY at runtime. Never log or return the key.
import { randomUUID } from 'node:crypto'
import { Svix } from 'svix'

// Metadata-only event types. Never include message text, keys or private payloads.
export const HAMTA_WEBHOOK_EVENTS = Object.freeze({
  MESSAGE_DELIVERED: 'hamta.message.delivered',
  PEER_VERIFIED: 'hamta.peer.verified',
  CHANNEL_JOINED: 'hamta.channel.joined',
  FILE_TRANSFER_COMPLETED: 'hamta.file_transfer.completed',
})

export function createSvixWebhookDispatcher(options = {}) {
  const env = options.env ?? process.env
  const apiKey = typeof env.SVIX_API_KEY === 'string' ? env.SVIX_API_KEY.trim() : ''
  const client = options.client ?? (apiKey === '' ? null : new Svix(apiKey))

  if (!client) {
    return {
      enabled: false,
      async send() {
        return { sent: false, reason: 'svix_not_configured' }
      },
    }
  }

  return {
    enabled: true,
    async send({ customerId, eventType, payload, eventId } = {}) {
      if (typeof customerId !== 'string' || customerId.trim() === '') {
        throw new TypeError('customerId is required')
      }
      if (typeof eventType !== 'string' || eventType.trim() === '') {
        throw new TypeError('eventType is required')
      }
      if (payload === null || typeof payload !== 'object' || Array.isArray(payload)) {
        throw new TypeError('payload must be an object')
      }

      const appId = customerId.trim()
      const type = eventType.trim()
      const id = eventId === undefined ? randomUUID() : eventId
      if (typeof id !== 'string' || id.trim() === '' || id.includes('.')) {
        throw new TypeError('eventId must be a non-empty string without dots')
      }

      // Svix signs each message to Standard Webhooks and handles retries and delivery logs.
      const message = await client.message.create(appId, {
        eventType: type,
        eventId: id,
        payload: { ...payload, type },
        application: { name: `Hamta customer ${appId}`, uid: appId },
      })

      return {
        sent: true,
        messageId: message.id,
        eventId: message.eventId ?? id,
        eventType: message.eventType ?? type,
      }
    },
  }
}
