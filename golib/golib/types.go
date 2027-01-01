package golib

// ---------------------------------------------------------------------------
// Data types exposed to mobile via gomobile bind.
// All fields use primitive types or string (gomobile limitation).
// ---------------------------------------------------------------------------

// TopicMessage represents a message received on a GossipSub topic.
type TopicMessage struct {
	SenderID  string
	Content   string
	Timestamp int64
}

// TopicStats holds live statistics for a subscribed topic.
type TopicStats struct {
	MeshPeerCount int64
	ProviderCount int64
	LastUpdated   int64
}

// TopicLogStats holds aggregated message statistics for a topic.
type TopicLogStats struct {
	MsgSent     int64
	MsgReceived int64
	PeerCount   int64
}

// PeerAnnouncement represents a peer's presence announcement.
type PeerAnnouncement struct {
	PeerID    string
	Timestamp int64
}

// TopicPeerAnnouncement represents a peer join/leave event on a topic.
type TopicPeerAnnouncement struct {
	PeerID    string
	TopicName string
	Action    string // "join" or "leave"
	Timestamp int64
}

// ProfileInfo describes a configuration profile.
type ProfileInfo struct {
	Title       string
	Description string
	UseCases    string
}

// ConfigFieldInfo describes a single configuration field for UI rendering.
type ConfigFieldInfo struct {
	Title       string
	Description string
	Impact      string
}

// FriendPeerInfo represents a friend/priority peer entry.
type FriendPeerInfo struct {
	PeerID       string
	LastActivity int64
	Tag          string
}

// ActiveTopicInfo represents an active topic with its last activity time.
type ActiveTopicInfo struct {
	TopicID      string
	LastActivity int64
}

// LogEntry represents a single structured log entry.
type LogEntry struct {
	Timestamp int64
	Level     string
	Component string
	Event     string
	Message   string
}

// BandwidthStats holds comprehensive bandwidth statistics.
type BandwidthStats struct {
	CurrentRateIn  float64
	CurrentRateOut float64

	SessionIn    int64
	SessionOut   int64
	SessionTotal int64

	SessionDuration float64

	DailyIn    int64
	DailyOut   int64
	DailyTotal int64

	ProjectedHourlyIn    int64
	ProjectedHourlyOut   int64
	ProjectedHourlyTotal int64

	AvgRateIn  float64
	AvgRateOut float64

	TotalIn  int64
	TotalOut int64
}

// TopicSubscription is an opaque handle returned when subscribing to a topic.
type TopicSubscription struct {
	// internal fields not exposed via gomobile
	topicName string
	cancel    func()
}
