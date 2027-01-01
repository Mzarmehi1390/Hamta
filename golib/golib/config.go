package golib

import (
	"encoding/json"
	"fmt"
	"time"
)

// ---------------------------------------------------------------------------
// P2PConfig holds all tuneable parameters for a P2P node.
// Exposed as a class with getters/setters via gomobile.
// ---------------------------------------------------------------------------

// P2PConfig is the primary configuration object for creating a P2P node.
type P2PConfig struct {
	// DHTMode controls Kademlia DHT participation: "client", "server", or "auto".
	DHTMode string

	// AppProtocolPrefix is the protocol namespace (default: "/p2pchat/").
	AppProtocolPrefix string

	// Connection manager watermarks.
	ConnLowWater  int64 // Minimum connections to maintain.
	ConnHighWater int64 // Maximum connections before pruning.
	ConnGracePeriod int64 // Grace period (seconds) for new connections.
	MinConnections int64
	MaxConnections int64

	// DiscoveryInterval is seconds between DHT discovery rounds.
	DiscoveryInterval int64

	// AnnouncementInterval is seconds between DHT self-announcements.
	AnnouncementInterval int64

	// Topic configuration.
	TopicTrackingInterval  int64  // Seconds between topic peer tracking.
	TopicMeshTargetPeers   int64  // Target number of peers per topic mesh.
	TopicMaxDHTProviders   int64  // Maximum DHT providers to look up per topic.
	TopicPeerSelectionMode string // Peer selection strategy ("hybrid", "proximity", "random").

	// Timeouts (in seconds).
	DialTimeout      int64
	BootstrapTimeout int64
	DHTPutTimeout  int64
	DHTFindTimeout int64

	// PubSub tuning.
	PubSubPeerExchange bool  // Enable GossipSub peer exchange.
	PubSubFloodPublish bool  // Flood-publish to all peers.
	PubSubQueueSize    int64 // Outbound message queue size.

	// Relay support (Circuit Relay v2).
	EnableRelay    bool
	RelayNodes     []string

	// Limits.
	MaxTopicMeshConns int64
	MaxTopics         int64
	MaxAppDHTConns    int64

	// Friend / focus peer management.
	FriendIdleTimeout      int64 // Seconds before idle friend is deprioritised.
	FocusedTopicMeshPeers  int64 // Target mesh peers for the focused topic.

	// Amino (public IPFS) DHT tuning.
	AminoProvideInterval    int64
	AppDHTPublishInterval   int64
	TopicIdleUnsubscribeTimeout int64

	// Amino hibernation. When connected peer count exceeds threshold the
	// Amino DHT goroutines are paused to save resources.
	AminoHibernateThreshold int64
	AminoWakeThreshold      int64

	// Lifecycle manager intervals (in seconds).
	LifecycleRefreshInterval          int64
	LifecycleActiveDiscoveryInterval  int64
	LifecycleMeteredRefreshInterval   int64
	LifecycleDormantRefreshInterval   int64

	// Routing table limits.
	MaxDHTRoutingPeersToKeep int64

	// Discovery connection limits per lifecycle phase.
	MaxDiscoveryConns        int64
	SettledDiscoveryConns    int64
	HibernatingDiscoveryConns int64
	SettledMinAppDHTPeers    int64
}

// DefaultConfig returns a P2PConfig with sensible defaults for mobile usage.
func DefaultConfig() *P2PConfig {
	return &P2PConfig{
		DHTMode:           "auto",
		AppProtocolPrefix: DefaultAppProtocolPrefix,

		EnableRelay:      true,

		ConnLowWater:    40,
		ConnHighWater:   96,
		ConnGracePeriod: 30,

		DiscoveryInterval:    300,  // 5 min
		AnnouncementInterval: 600,  // 10 min

		TopicTrackingInterval:  60,
		TopicMeshTargetPeers:   6,
		TopicMaxDHTProviders:   12,
		TopicPeerSelectionMode: "hybrid",

		DialTimeout:    15,
		DHTPutTimeout:  30,
		DHTFindTimeout: 30,

		PubSubPeerExchange: true,
		PubSubFloodPublish: true,
		PubSubQueueSize:    128,

		MaxTopicMeshConns: 12,
		MaxTopics:         50,
		MaxAppDHTConns:    24,

		FriendIdleTimeout:     1800, // 30 min
		FocusedTopicMeshPeers: 8,

		AminoProvideInterval:        900,  // 15 min
		AppDHTPublishInterval:       300,  // 5 min
		TopicIdleUnsubscribeTimeout: 3600, // 1 hour

		AminoHibernateThreshold: 20,
		AminoWakeThreshold:      5,

		LifecycleRefreshInterval:         60,
		LifecycleActiveDiscoveryInterval: 30,
		LifecycleMeteredRefreshInterval:  120,
		LifecycleDormantRefreshInterval:  300,

		MaxDHTRoutingPeersToKeep: 100,

		MaxDiscoveryConns:         20,
		SettledDiscoveryConns:     10,
		HibernatingDiscoveryConns: 4,
		SettledMinAppDHTPeers:     3,
	}
}

// Clone returns a deep copy of the config.
func (c *P2PConfig) Clone() *P2PConfig {
	cp := *c
	if c.RelayNodes != nil {
		cp.RelayNodes = append([]string{}, c.RelayNodes...)
	}
	return &cp
}

// ToJSON serialises the config to JSON.
func (c *P2PConfig) ToJSON() string {
	b, _ := json.MarshalIndent(c, "", "  ")
	return string(b)
}

// Validate checks that the config values are within acceptable ranges.
func (c *P2PConfig) Validate() error {
	if c.ConnLowWater < 1 {
		return fmt.Errorf("ConnLowWater must be >= 1")
	}
	if c.ConnHighWater < c.ConnLowWater {
		return fmt.Errorf("ConnHighWater must be >= ConnLowWater")
	}
	if c.MaxTopics < 1 {
		return fmt.Errorf("MaxTopics must be >= 1")
	}
	if c.TopicMeshTargetPeers < 1 {
		return fmt.Errorf("TopicMeshTargetPeers must be >= 1")
	}
	return nil
}

// ConfigFromJSON parses a JSON string into a P2PConfig.
func ConfigFromJSON(jsonStr string) (*P2PConfig, error) {
	cfg := DefaultConfig()
	if err := json.Unmarshal([]byte(jsonStr), cfg); err != nil {
		return nil, fmt.Errorf("failed to parse config JSON: %w", err)
	}
	return cfg, nil
}

// ApplyDebugNetworkMode applies aggressive settings useful for local testing.
func ApplyDebugNetworkMode(cfg *P2PConfig) {
	cfg.DiscoveryInterval = 10
	cfg.AnnouncementInterval = 15
	cfg.TopicTrackingInterval = 5
	cfg.LifecycleRefreshInterval = 10
	cfg.LifecycleActiveDiscoveryInterval = 5
	cfg.ConnLowWater = 4
	cfg.ConnHighWater = 12
}

// NodeConfig holds minimal node construction parameters.
type NodeConfig struct {
	PrivateKeyBase64 string
	Port             int64
}

// ---------------------------------------------------------------------------
// Config field descriptions for UI rendering.
// ---------------------------------------------------------------------------

// configDescription maps field names to human-readable info.
var configDescriptions = map[string]ConfigFieldInfo{
	"DHTMode":            {Title: "DHT Mode", Description: "Controls DHT participation mode", Impact: "Affects discoverability and resource usage"},
	"ConnLowWater":       {Title: "Min Connections", Description: "Minimum number of connections to maintain", Impact: "Lower saves battery, higher improves reliability"},
	"ConnHighWater":      {Title: "Max Connections", Description: "Maximum connections before pruning", Impact: "Higher uses more resources but improves connectivity"},
	"DiscoveryInterval":  {Title: "Discovery Interval", Description: "Seconds between DHT discovery rounds", Impact: "Lower finds peers faster but uses more bandwidth"},
	"TopicMeshTargetPeers": {Title: "Topic Mesh Peers", Description: "Target peers per topic mesh", Impact: "Higher improves message delivery reliability"},
}

// ConfigDescriptions returns all config field descriptions.
var ConfigDescriptions = configDescriptions

// GetConfigFieldDescriptions returns field descriptions as JSON.
func GetConfigFieldDescriptions() string {
	b, _ := json.Marshal(configDescriptions)
	return string(b)
}

// GetConfigDescriptionsJSON returns config descriptions as JSON.
func GetConfigDescriptionsJSON() string {
	return GetConfigFieldDescriptions()
}

// ---------------------------------------------------------------------------
// Duration helpers
// ---------------------------------------------------------------------------

func secondsToDuration(secs int64) time.Duration {
	return time.Duration(secs) * time.Second
}
