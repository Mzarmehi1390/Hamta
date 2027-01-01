package golib

import (
	"encoding/json"
)

// ---------------------------------------------------------------------------
// ProfileType enumerates the built-in configuration profiles.
// ---------------------------------------------------------------------------

// ProfileType is a string identifier for a configuration preset.
type ProfileType string

const (
	ProfileDefault    ProfileType = "default"
	ProfileLowPower   ProfileType = "low_power"
	ProfilePerformance ProfileType = "performance"
	ProfilePrivacy    ProfileType = "privacy"
)

// profileCatalog maps profile names to their metadata.
var profileCatalog = map[ProfileType]ProfileInfo{
	ProfileDefault: {
		Title:       "Default",
		Description: "Balanced profile suitable for most usage",
		UseCases:    "General messaging, group chats",
	},
	ProfileLowPower: {
		Title:       "Low Power",
		Description: "Reduced connections and discovery for battery saving",
		UseCases:    "Background operation, metered networks",
	},
	ProfilePerformance: {
		Title:       "Performance",
		Description: "Aggressive discovery and higher connection limits",
		UseCases:    "Active group chats, file sharing",
	},
	ProfilePrivacy: {
		Title:       "Privacy",
		Description: "Minimal DHT participation, reduced fingerprint",
		UseCases:    "Privacy-sensitive communications",
	},
}

// GetAvailableProfiles returns a slice of profile names.
func GetAvailableProfiles() []string {
	return []string{
		string(ProfileDefault),
		string(ProfileLowPower),
		string(ProfilePerformance),
		string(ProfilePrivacy),
	}
}

// GetAvailableProfilesJSON returns available profile names as JSON.
func GetAvailableProfilesJSON() string {
	b, _ := json.Marshal(GetAvailableProfiles())
	return string(b)
}

// GetProfileDescriptions returns human-readable profile descriptions.
func GetProfileDescriptions() string {
	b, _ := json.MarshalIndent(profileCatalog, "", "  ")
	return string(b)
}

// GetProfileDescriptionsJSON returns profile descriptions as JSON.
func GetProfileDescriptionsJSON() string {
	return GetProfileDescriptions()
}

// ProfileDescriptions is the exported catalog – kept for backward compat.
var ProfileDescriptions = profileCatalog

// GetPresetConfig returns a P2PConfig tailored for the given profile name.
func GetPresetConfig(profile string) *P2PConfig {
	return DefaultConfig()
}

// GetDefaultConfigForProfile returns a P2PConfig for the named profile.
func GetDefaultConfigForProfile(profile string) string {
	cfg := DefaultConfig()

	switch ProfileType(profile) {
	case ProfileLowPower:
		cfg.ConnLowWater = 12
		cfg.ConnHighWater = 32
		cfg.DiscoveryInterval = 600
		cfg.AnnouncementInterval = 1200
		cfg.TopicMeshTargetPeers = 3
		cfg.MaxTopicMeshConns = 6
		cfg.MaxAppDHTConns = 8
		cfg.LifecycleRefreshInterval = 120
		cfg.LifecycleActiveDiscoveryInterval = 60
		cfg.LifecycleMeteredRefreshInterval = 300
		cfg.LifecycleDormantRefreshInterval = 600

	case ProfilePerformance:
		cfg.ConnLowWater = 80
		cfg.ConnHighWater = 200
		cfg.DiscoveryInterval = 120
		cfg.AnnouncementInterval = 300
		cfg.TopicMeshTargetPeers = 10
		cfg.TopicMaxDHTProviders = 24
		cfg.MaxTopicMeshConns = 20
		cfg.MaxAppDHTConns = 48
		cfg.FocusedTopicMeshPeers = 12
		cfg.LifecycleRefreshInterval = 30
		cfg.LifecycleActiveDiscoveryInterval = 15

	case ProfilePrivacy:
		cfg.DHTMode = "client"
		cfg.ConnLowWater = 20
		cfg.ConnHighWater = 48
		cfg.DiscoveryInterval = 600
		cfg.AnnouncementInterval = 1800
		cfg.TopicMeshTargetPeers = 4
		cfg.PubSubPeerExchange = false
		cfg.PubSubFloodPublish = false
		cfg.MaxAppDHTConns = 12
		cfg.AminoHibernateThreshold = 10

	default:
		// ProfileDefault — use DefaultConfig as-is.
	}

	return cfg.ToJSON()
}
