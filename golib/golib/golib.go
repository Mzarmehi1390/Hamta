// Package golib provides a mobile-friendly P2P networking library built on libp2p.
//
// It is designed to be compiled with gomobile bind to produce an AAR (Android)
// or xcframework (iOS). The primary entry point is P2PNode, which wraps a full
// libp2p host with GossipSub pub/sub, Kademlia DHT discovery, direct messaging,
// connection priority management, and adaptive lifecycle management.
//
// Module: github.com/example/p2pchat/golib
package golib

// Version constants – exposed via Golib.VersionMajor / Minor / Patch in Java.
const (
	VersionMajor = 1
	VersionMinor = 0
	VersionPatch = 0
)

// Component names used in logging.
const (
	ComponentBootstrap  = "bootstrap"
	ComponentDHT        = "dht"
	ComponentNode       = "node"
	ComponentPubSub     = "pubsub"
	ComponentStream     = "stream"
	ComponentTopics     = "topics"
	ComponentBandwidth  = "bandwidth"
	ComponentConnMgr    = "connmgr"
	ComponentDiscovery  = "discovery"
	ComponentLifecycle  = "lifecycle"
	ComponentP2P        = "p2p"
	ComponentRelay      = "relay"
)

// DefaultAppProtocolPrefix is the libp2p protocol namespace for this application.
const DefaultAppProtocolPrefix = "/p2pchat/"

// DiscoveryTopic is the default GossipSub topic used for peer discovery announcements.
const DiscoveryTopic = "p2pchat-discovery"

// TopicPrefix is prepended to user-facing topic names to form the full GossipSub topic ID.
const TopicPrefix = "/p2pchat/topic/"

// Log level strings.
const (
	LogLevelDebug = "debug"
	LogLevelInfo  = "info"
	LogLevelWarn  = "warn"
	LogLevelError = "error"
)

// GetVersion returns the library version as a human-readable string.
func GetVersion() string {
	return "1.0.0"
}

// FormatBytes formats a byte count into a human-readable string (e.g. "1.5 MB").
func FormatBytes(n int64) string {
	const (
		KB = 1024
		MB = KB * 1024
		GB = MB * 1024
	)
	switch {
	case n >= GB:
		return formatFloat(float64(n)/float64(GB)) + " GB"
	case n >= MB:
		return formatFloat(float64(n)/float64(MB)) + " MB"
	case n >= KB:
		return formatFloat(float64(n)/float64(KB)) + " KB"
	default:
		return formatInt(n) + " B"
	}
}

// FormatRate formats a bytes-per-second rate into a human-readable string.
func FormatRate(rate float64) string {
	const (
		KB = 1024.0
		MB = KB * 1024
	)
	switch {
	case rate >= MB:
		return formatFloat(rate/MB) + " MB/s"
	case rate >= KB:
		return formatFloat(rate/KB) + " KB/s"
	default:
		return formatFloat(rate) + " B/s"
	}
}

// TruncateMessage truncates a message to maxLen runes, appending "…" if truncated.
func TruncateMessage(msg string, maxLen int64) string {
	runes := []rune(msg)
	if int64(len(runes)) <= maxLen {
		return msg
	}
	return string(runes[:maxLen]) + "…"
}

// TruncatePeerID returns a shortened version of a peer ID for display.
func TruncatePeerID(peerID string) string {
	if len(peerID) <= 12 {
		return peerID
	}
	return peerID[:6] + "…" + peerID[len(peerID)-6:]
}
