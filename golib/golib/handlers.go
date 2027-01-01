package golib

// ---------------------------------------------------------------------------
// Callback interfaces for mobile consumers.
// gomobile bind exposes these as Java/ObjC interfaces.
// Two variants exist: the plain interface (used by Node) and the Mobile*
// variant (used by P2PNode) — they are functionally identical but kept
// separate so gomobile generates distinct proxy classes.
// ---------------------------------------------------------------------------

// MessageHandler receives direct peer-to-peer messages (used by Node).
type MessageHandler interface {
	OnMessage(senderID, content string)
}

// ConnectionHandler receives peer connection/disconnection events (used by Node).
type ConnectionHandler interface {
	OnConnected(peerID string)
	OnDisconnected(peerID string)
}

// PeerAddressHandler receives peer address update notifications (used by Node).
type PeerAddressHandler interface {
	OnPeerAddressUpdated(peerID, addresses string)
}

// TopicMessageHandler receives topic (PubSub) messages (used by Node).
type TopicMessageHandler interface {
	OnTopicMessage(topic, senderID, content string, timestamp int64)
}

// TopicPeerHandler receives topic peer join/leave events (used by Node).
type TopicPeerHandler interface {
	OnTopicPeerUpdate(topic, peerID, action string)
}

// ---------------------------------------------------------------------------
// Mobile variants — identical signatures, distinct types for gomobile.
// ---------------------------------------------------------------------------

// MobileMessageHandler receives direct peer-to-peer messages (used by P2PNode).
type MobileMessageHandler interface {
	OnMessage(senderID, content string)
}

// MobileConnectionHandler receives peer connection/disconnection events (used by P2PNode).
type MobileConnectionHandler interface {
	OnConnected(peerID string)
	OnDisconnected(peerID string)
}

// MobilePeerAddressHandler receives peer address update notifications (used by P2PNode).
type MobilePeerAddressHandler interface {
	OnPeerAddressUpdated(peerID, addresses string)
}

// MobileTopicMessageHandler receives topic (PubSub) messages (used by P2PNode).
type MobileTopicMessageHandler interface {
	OnTopicMessage(topic, senderID, content string, timestamp int64)
}

// MobileTopicPeerHandler receives topic peer join/leave events (used by P2PNode).
type MobileTopicPeerHandler interface {
	OnTopicPeerUpdate(topic, peerID, action string)
}

// ---------------------------------------------------------------------------
// Internal adapter types – bridge Mobile* interfaces to plain interfaces
// so the core Node code only deals with one set of callbacks.
// ---------------------------------------------------------------------------

type messageHandlerAdapter struct {
	h  MobileMessageHandler
	fn func(string, string)
}

func (a *messageHandlerAdapter) OnMessage(senderID, content string) {
	if a.fn != nil {
		a.fn(senderID, content)
		return
	}
	if a.h != nil {
		a.h.OnMessage(senderID, content)
	}
}

type connectionHandlerAdapter struct {
	h  MobileConnectionHandler
	fn func(string, bool)
}

func (a *connectionHandlerAdapter) OnConnected(peerID string) {
	if a.fn != nil { a.fn(peerID, true); return }
	if a.h != nil { a.h.OnConnected(peerID) }
}
func (a *connectionHandlerAdapter) OnDisconnected(peerID string) {
	if a.fn != nil { a.fn(peerID, false); return }
	if a.h != nil { a.h.OnDisconnected(peerID) }
}

type peerAddressHandlerAdapter struct{ h MobilePeerAddressHandler }

func (a *peerAddressHandlerAdapter) OnPeerAddressUpdated(peerID, addrs string) {
	a.h.OnPeerAddressUpdated(peerID, addrs)
}

type topicMessageHandlerAdapter struct{ h MobileTopicMessageHandler }

func (a *topicMessageHandlerAdapter) OnTopicMessage(topic, sender, content string, ts int64) {
	a.h.OnTopicMessage(topic, sender, content, ts)
}

type topicPeerHandlerAdapter struct{ h MobileTopicPeerHandler }

func (a *topicPeerHandlerAdapter) OnTopicPeerUpdate(topic, peerID, action string) {
	a.h.OnTopicPeerUpdate(topic, peerID, action)
}

// PeerAddressUpdateCallback is an internal callback type for the address book.
type PeerAddressUpdateCallback func(peerID, addresses string)
