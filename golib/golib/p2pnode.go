package golib

import (
	"context"
	"encoding/json"
	"fmt"
	"sync"
	"time"

	dht "github.com/libp2p/go-libp2p-kad-dht"
	pubsub "github.com/libp2p/go-libp2p-pubsub"
	"github.com/libp2p/go-libp2p/core/host"
	"github.com/libp2p/go-libp2p/core/peer"
	ma "github.com/multiformats/go-multiaddr"

	relayclient "github.com/libp2p/go-libp2p/p2p/protocol/circuitv2/client"
)

// ---------------------------------------------------------------------------
// P2PNode — the top-level mobile-facing P2P node.
// ---------------------------------------------------------------------------

// P2PNode wraps a Node with topic-based messaging, lifecycle management,
// DHT discovery, and bandwidth tracking. All public methods are safe for
// concurrent use from Kotlin/Swift via gomobile.
type P2PNode struct {
	mu   sync.RWMutex
	node *Node

	// libp2p components
	aminoDHT *dht.IpfsDHT // Public Amino DHT for global discovery
	appDHT   *dht.IpfsDHT // Private app DHT for topic-scoped content
	ps       *pubsub.PubSub

	cfg      *P2PConfig
	ctx      context.Context
	cancel   context.CancelFunc

	// Internal managers
	topics      *topicManager
	connPrio    *ConnectionPriorityManager
	lifecycle   *LifecycleManager
	discovery   *FocusedDiscoveryEngine
	bandwidth   *BandwidthTracker

	// Friend peers — persistent peer IDs to always keep connected
	friends   map[string]bool
	friendsMu sync.RWMutex

	// Handlers (mobile callbacks)
	msgHandler      MobileMessageHandler
	connHandler     MobileConnectionHandler
	addrHandler     MobilePeerAddressHandler
	topicMsgHandler MobileTopicMessageHandler
	topicPeerHandler MobileTopicPeerHandler

	// State
	started      bool
	profileName  string

	// Focus / priority compatibility state
	focusPeerMu    sync.RWMutex
	focusPeerID    string
	focusTopicMu   sync.RWMutex
	focusTopicID   string
	activeTopicsMu sync.RWMutex
	activeTopics   string

	// Circuit Relay v2 state
	relayNodes      []string
	relayMu         sync.RWMutex
	relayStatus     map[string]map[string]interface{}
	relayCancel     context.CancelFunc
	relayDiscovery  *RelayDiscoveryManager
}


// ---------------------------------------------------------------------------
// Factory functions (exported for gomobile)
// ---------------------------------------------------------------------------

// NewP2PNode creates a P2PNode with default configuration.
func NewP2PNode(privateKeyBase64 string, port int64) (*P2PNode, error) {
	return newP2PNode(privateKeyBase64, port, DefaultConfig(), "default")
}

// CreateP2PNodeWithProfile creates a P2PNode with a named profile.
func CreateP2PNodeWithProfile(privateKeyBase64 string, port int64, profile string) (*P2PNode, error) {
	cfg := GetPresetConfig(profile)
	return newP2PNode(privateKeyBase64, port, cfg, profile)
}

// CreateP2PNodeWithProfileAndMode creates with profile + metered flag.
func CreateP2PNodeWithProfileAndMode(privateKeyBase64 string, port int64, profile string, metered bool) (*P2PNode, error) {
	cfg := GetPresetConfig(profile)
	pn, err := newP2PNode(privateKeyBase64, port, cfg, profile)
	if err != nil {
		return nil, err
	}
	pn.SetMeteredMode(metered)
	return pn, nil
}

// CreateP2PNodeWithConfigJSON creates with config provided as JSON.
func CreateP2PNodeWithConfigJSON(privateKeyBase64 string, port int64, configJSON string) (*P2PNode, error) {
	cfg, err := ConfigFromJSON(configJSON)
	if err != nil {
		return nil, fmt.Errorf("invalid config JSON: %w", err)
	}
	return newP2PNode(privateKeyBase64, port, cfg, "custom")
}

// newP2PNode is the internal constructor.
func newP2PNode(privateKeyBase64 string, port int64, cfg *P2PConfig, profile string) (*P2PNode, error) {
	// Relay discovery manager is created before the host so its peer source
	// can be wired into AutoRelay for runtime candidate updates.
	var relayDiscovery *RelayDiscoveryManager
	var relayPeerSource func(context.Context, int) <-chan peer.AddrInfo
	if cfg != nil && cfg.EnableRelay {
		relayDiscovery, relayPeerSource = NewRelayDiscoveryManager(context.Background(), cfg.RelayNodes)
	}

	node, err := NewNodeWithConfig(privateKeyBase64, port, cfg, relayPeerSource)
	if err != nil {
		return nil, err
	}

	ctx, cancel := context.WithCancel(context.Background())

	pn := &P2PNode{
		node:           node,
		cfg:            cfg.Clone(),
		ctx:            ctx,
		cancel:         cancel,
		friends:        make(map[string]bool),
		relayStatus:     make(map[string]map[string]interface{}),
		profileName:    profile,
		relayDiscovery: relayDiscovery,
	}

	// Attach host to discovery manager.
	if relayDiscovery != nil {
		relayDiscovery.SetHost(node.host)
	}

	// Initialize internal managers.
	// Configure relay nodes from config.
	if cfg.EnableRelay {
		pn.relayNodes = append([]string{}, cfg.RelayNodes...)
	}

	pn.bandwidth = newBandwidthTracker()
	pn.connPrio = newConnectionPriorityManager(node.host, cfg)
	pn.lifecycle = newLifecycleManager(pn)
	pn.discovery = newFocusedDiscoveryEngine(pn)

	// Wire internal message handler to the underlying node.
	node.SetMessageHandler(&messageHandlerAdapter{fn: func(peerID, message string) {
		pn.mu.RLock()
		h := pn.msgHandler
		pn.mu.RUnlock()
		if h != nil {
			h.OnMessage(peerID, message)
		}
	}})

	node.SetConnectionHandler(&connectionHandlerAdapter{fn: func(peerID string, connected bool) {
		pn.mu.RLock()
		h := pn.connHandler
		pn.mu.RUnlock()
		if h != nil {
			if connected {
				h.OnConnected(peerID)
			} else {
				h.OnDisconnected(peerID)
			}
		}
		// Notify connPrio of changes.
		if pn.connPrio != nil {
			pn.connPrio.onConnectionChanged(peerID, connected)
		}
	}})

	LogInfo(ComponentP2P, fmt.Sprintf("P2PNode created, profile=%s, peer=%s",
		profile, node.GetPeerID()))
	return pn, nil
}

// ---------------------------------------------------------------------------
// Lifecycle
// ---------------------------------------------------------------------------

// Start starts the P2P node's networking, DHT, PubSub, and managers.
func (pn *P2PNode) Start() error {
	pn.mu.Lock()
	defer pn.mu.Unlock()

	if pn.started {
		return fmt.Errorf("already started")
	}
	pn.started = true

	LogInfo(ComponentP2P, "starting P2PNode")

	// Start underlying network node.
	if err := pn.node.Start(); err != nil {
		pn.started = false
		return err
	}

	// Initialize Amino DHT.
	aminoDHT, err := createAminoDHT(pn.ctx, pn.node.host, pn.cfg)
	if err != nil {
		LogWarn(ComponentDHT, "amino DHT init failed: "+err.Error())
	} else {
		pn.aminoDHT = aminoDHT
	}

	// Initialize App DHT.
	appDHT, err := createAppDHT(pn.ctx, pn.node.host, pn.cfg)
	if err != nil {
		LogWarn(ComponentDHT, "app DHT init failed: "+err.Error())
	} else {
		pn.appDHT = appDHT
	}

	// Initialize GossipSub.
	ps, err := createPubSub(pn.ctx, pn.node.host, pn.cfg)
	if err != nil {
		LogWarn(ComponentPubSub, "pubsub init failed: "+err.Error())
	} else {
		pn.ps = ps
	}

	// Initialize topic manager.
	pn.topics = newTopicManager(pn.ctx, pn.node.host, pn.ps, pn.aminoDHT, pn.appDHT, pn.cfg)

	// Wire topic handlers.
	pn.topics.setTopicMessageHandler(func(topic, peerID, message string) {
		pn.mu.RLock()
		h := pn.topicMsgHandler
		pn.mu.RUnlock()
		if h != nil {
			h.OnTopicMessage(topic, peerID, message, time.Now().Unix())
		}
	})
	pn.topics.setTopicPeerHandler(func(topic, peerID string, joined bool) {
		pn.mu.RLock()
		h := pn.topicPeerHandler
		pn.mu.RUnlock()
		if h != nil {
			if joined {
					h.OnTopicPeerUpdate(topic, peerID, "joined")
			} else {
					h.OnTopicPeerUpdate(topic, peerID, "left")
			}
		}
	})

	// Start lifecycle manager.
	pn.lifecycle.start()

	// Start bandwidth tracker.
	pn.bandwidth.start(pn.ctx)

	// Start stats aggregator.
	StartStatsAggregator()

	// Start relay discovery + reservations if configured.
	if pn.cfg != nil && pn.cfg.EnableRelay {
		if pn.relayDiscovery != nil {
			go pn.relayDiscovery.RunDiscovery(pn.ctx)
		}
		if len(pn.relayNodes) > 0 {
			pn.StartRelayReservations()
		}
	}

	LogInfo(ComponentP2P, "P2PNode started")
	return nil
}

// Stop gracefully shuts down the node and all managers.
func (pn *P2PNode) Stop() error {
	pn.mu.Lock()
	defer pn.mu.Unlock()

	if !pn.started {
		return nil
	}
	pn.started = false

	LogInfo(ComponentP2P, "stopping P2PNode")

	StopStatsAggregator()

	// Stop relay reservation loop.
	pn.StopRelayReservations()
	if pn.relayDiscovery != nil {
		pn.relayDiscovery.Stop()
	}

	if pn.lifecycle != nil {
		pn.lifecycle.stop()
	}
	if pn.topics != nil {
		pn.topics.closeAll()
	}
	if pn.aminoDHT != nil {
		pn.aminoDHT.Close()
	}
	if pn.appDHT != nil {
		pn.appDHT.Close()
	}

	pn.cancel()
	return pn.node.Stop()
}

// ---------------------------------------------------------------------------
// Direct messaging
// ---------------------------------------------------------------------------

// SendMessage sends a direct message to a peer.
func (pn *P2PNode) SendMessage(peerID, content string) error {
	return pn.node.SendMessage(peerID, content)
}

// ConnectAndSendMessage connects to a peer by multiaddr and sends a message.
func (pn *P2PNode) ConnectAndSendMessage(peerAddr, content string) error {
	return pn.node.ConnectAndSendMessage(peerAddr, content)
}

// ---------------------------------------------------------------------------
// Topic-based messaging
// ---------------------------------------------------------------------------

// SubscribeTopic subscribes to a named topic.
func (pn *P2PNode) SubscribeTopic(topic string) error {
	if pn.topics == nil {
		return fmt.Errorf("not started")
	}
	return pn.topics.subscribe(topic)
}

// UnsubscribeTopic unsubscribes from a topic.
func (pn *P2PNode) UnsubscribeTopic(topic string) error {
	if pn.topics == nil {
		return fmt.Errorf("not started")
	}
	return pn.topics.unsubscribe(topic)
}

// PublishToTopic publishes a message to a topic.
func (pn *P2PNode) PublishToTopic(topic, message string) error {
	if pn.topics == nil {
		return fmt.Errorf("not started")
	}
	return pn.topics.publish(topic, message)
}

// GetTopicPeers returns peer IDs subscribed to a topic as JSON.
func (pn *P2PNode) GetTopicPeers(topic string) string {
	if pn.topics == nil {
		return "[]"
	}
	return pn.topics.getPeers(topic)
}

// GetTopicProviders searches DHT for topic providers. Returns JSON.
func (pn *P2PNode) GetTopicProviders(topic string) string {
	if pn.topics == nil {
		return "[]"
	}
	return pn.topics.getProviders(topic)
}

// GetTopicStats returns stats for a specific topic as JSON.
func (pn *P2PNode) GetTopicStats(topic string) string {
	if pn.topics == nil {
		return "{}"
	}
	return pn.topics.getStats(topic)
}

// GetAllTopicStats returns stats for all topics as JSON.
func (pn *P2PNode) GetAllTopicStats() string {
	if pn.topics == nil {
		return "{}"
	}
	return pn.topics.getAllStats()
}

// GetSubscribedTopics returns list of subscribed topics as JSON.
func (pn *P2PNode) GetSubscribedTopics() string {
	if pn.topics == nil {
		return "[]"
	}
	return pn.topics.getSubscribed()
}

// GetActiveTopicInfo returns info about currently active topics with peers.
func (pn *P2PNode) GetActiveTopicInfo() string {
	if pn.topics == nil {
		return "[]"
	}
	return pn.topics.getActiveInfo()
}

// RefreshTopicPeers triggers a DHT peer refresh for a topic.
func (pn *P2PNode) RefreshTopicPeers(topic string) error {
	if pn.topics == nil {
		return fmt.Errorf("not started")
	}
	return pn.topics.refreshPeers(topic)
}

// SetTopicPassword protects a topic with a password (key derivation).
func (pn *P2PNode) SetTopicPassword(topic, password string) error {
	if pn.topics == nil {
		return fmt.Errorf("not started")
	}
	return pn.topics.setPassword(topic, password)
}

// ClearTopicPassword removes password protection from a topic.
func (pn *P2PNode) ClearTopicPassword(topic string) error {
	if pn.topics == nil {
		return fmt.Errorf("not started")
	}
	return pn.topics.clearPassword(topic)
}

// ---------------------------------------------------------------------------
// Handler setters (mobile callbacks)
// ---------------------------------------------------------------------------

// SetMobileMessageHandler sets the direct message callback (mobile-friendly).
func (pn *P2PNode) SetMobileMessageHandler(h MobileMessageHandler) {
	pn.mu.Lock()
	defer pn.mu.Unlock()
	pn.msgHandler = h
}

// SetMobileConnectionHandler sets the connection event callback.
func (pn *P2PNode) SetMobileConnectionHandler(h MobileConnectionHandler) {
	pn.mu.Lock()
	defer pn.mu.Unlock()
	pn.connHandler = h
}

// SetMobilePeerAddressHandler sets the peer address update callback.
func (pn *P2PNode) SetMobilePeerAddressHandler(h MobilePeerAddressHandler) {
	pn.mu.Lock()
	defer pn.mu.Unlock()
	pn.addrHandler = h
}

// SetMobileTopicMessageHandler sets the topic message callback.
func (pn *P2PNode) SetMobileTopicMessageHandler(h MobileTopicMessageHandler) {
	pn.mu.Lock()
	defer pn.mu.Unlock()
	pn.topicMsgHandler = h
}

// SetMobileTopicPeerHandler sets the topic peer join/leave callback.
func (pn *P2PNode) SetMobileTopicPeerHandler(h MobileTopicPeerHandler) {
	pn.mu.Lock()
	defer pn.mu.Unlock()
	pn.topicPeerHandler = h
}

// ---------------------------------------------------------------------------
// Peer & connection delegation
// ---------------------------------------------------------------------------

// GetPeerID returns this node's peer ID.
func (pn *P2PNode) GetPeerID() string {
	return pn.node.GetPeerID()
}

// ConnectToPeer connects to a peer by multiaddr.
func (pn *P2PNode) ConnectToPeer(addr string) error {
	return pn.node.ConnectToPeer(addr)
}

// ConnectToPeerByID connects using DHT to find the peer.
func (pn *P2PNode) ConnectToPeerByID(peerID string) error {
	return pn.node.ConnectToPeerByID(peerID)
}

// Disconnect disconnects from a peer.
func (pn *P2PNode) Disconnect(peerID string) error {
	return pn.node.Disconnect(peerID)
}

// IsConnected checks if a peer is connected.
func (pn *P2PNode) IsConnected(peerID string) bool {
	return pn.node.IsConnected(peerID)
}

// GetConnectedPeers returns connected peer IDs as JSON.
func (pn *P2PNode) GetConnectedPeers() string {
	return pn.node.GetConnectedPeers()
}

// GetKnownPeers returns all known peer IDs as JSON.
func (pn *P2PNode) GetKnownPeers() string {
	return pn.node.GetKnownPeers()
}

// FindPeer locates a peer via DHT.
func (pn *P2PNode) FindPeer(peerID string) (string, error) {
	return pn.node.FindPeer(peerID)
}

// FindPeerInfo returns detailed info for a peer.
func (pn *P2PNode) FindPeerInfo(peerID string) string {
	return pn.node.FindPeerInfo(peerID)
}

// GetPeerConnectionInfo returns connection details for a peer.
func (pn *P2PNode) GetPeerConnectionInfo(peerID string) string {
	return pn.node.GetPeerConnectionInfo(peerID)
}

// HasActiveStream checks for an open stream to a peer.
func (pn *P2PNode) HasActiveStream(peerID string) bool {
	return pn.node.HasActiveStream(peerID)
}

// ---------------------------------------------------------------------------
// Addresses & network info
// ---------------------------------------------------------------------------

// GetMultiaddrs returns listen addresses as JSON.
func (pn *P2PNode) GetMultiaddrs() string {
	return pn.node.GetMultiaddrs()
}

// GetAllMultiaddrs returns all known addresses.
func (pn *P2PNode) GetAllMultiaddrs() string {
	return pn.node.GetAllMultiaddrs()
}

// GetMyPublicAddress returns best public address.
func (pn *P2PNode) GetMyPublicAddress() string {
	return pn.node.GetMyPublicAddress()
}

// GetObservedAddresses returns observed addresses.
func (pn *P2PNode) GetObservedAddresses() string {
	return pn.node.GetObservedAddresses()
}

// GetObservedPublicIP returns the observed public IP.
func (pn *P2PNode) GetObservedPublicIP() string {
	return pn.node.GetObservedPublicIP()
}

// GetPublicAddresses returns public listen addresses.
func (pn *P2PNode) GetPublicAddresses() string {
	return pn.node.GetPublicAddresses()
}

// ---------------------------------------------------------------------------
// Bandwidth
// ---------------------------------------------------------------------------

// GetBandwidthStats returns bandwidth statistics as JSON.
func (pn *P2PNode) GetBandwidthStats() string {
	if pn.bandwidth == nil {
		return "{}"
	}
	return pn.bandwidth.GetStatsJSON()
}

// GetBandwidthStatsAsObject returns BandwidthStats struct for gomobile.
func (pn *P2PNode) GetBandwidthStatsAsObject() *BandwidthStats {
	if pn.bandwidth == nil {
		return &BandwidthStats{}
	}
	return pn.bandwidth.GetStats()
}

// RestoreDailyBandwidthCache restores daily bandwidth from a JSON cache.
func (pn *P2PNode) RestoreDailyBandwidthCache(jsonCache string) {
	if pn.bandwidth != nil {
		pn.bandwidth.RestoreDailyCache(jsonCache)
	}
}

// ---------------------------------------------------------------------------
// DHT & Discovery
// ---------------------------------------------------------------------------

// Announce announces this node on both DHTs.
func (pn *P2PNode) Announce() error {
	return pn.node.Announce()
}

// RefreshDHT triggers DHT routing table refresh.
func (pn *P2PNode) RefreshDHT() error {
	return pn.node.RefreshDHT()
}

// GetDHTStatus returns combined DHT status as JSON.
func (pn *P2PNode) GetDHTStatus() string {
	status := map[string]interface{}{
		"amino": dhtStatusJSON(pn.aminoDHT),
		"app":   dhtStatusJSON(pn.appDHT),
	}
	data, _ := json.Marshal(status)
	return string(data)
}

func dhtStatusJSON(d *dht.IpfsDHT) map[string]interface{} {
	if d == nil {
		return map[string]interface{}{"status": "not_initialized"}
	}
	rt := d.RoutingTable()
	return map[string]interface{}{
		"size":    rt.Size(),
		"buckets": 0,
	}
}

// SmallRandomWalk performs a short random walk.
func (pn *P2PNode) SmallRandomWalk(count int64) {
	pn.node.SmallRandomWalk(count)
}

// ---------------------------------------------------------------------------
// Friends management
// ---------------------------------------------------------------------------

// AddFriend adds a peer ID to the friend set.
func (pn *P2PNode) AddFriend(peerID string) {
	pn.friendsMu.Lock()
	defer pn.friendsMu.Unlock()
	pn.friends[peerID] = true
	LogInfo(ComponentP2P, "friend added: "+TruncatePeerID(peerID))
}

// RemoveFriend removes a peer ID from the friend set.
func (pn *P2PNode) RemoveFriend(peerID string) {
	pn.friendsMu.Lock()
	defer pn.friendsMu.Unlock()
	delete(pn.friends, peerID)
}

// IsFriend checks whether a peer is in the friend set.
func (pn *P2PNode) IsFriend(peerID string) bool {
	pn.friendsMu.RLock()
	defer pn.friendsMu.RUnlock()
	return pn.friends[peerID]
}

// GetFriends returns friend peer IDs as JSON.
func (pn *P2PNode) GetFriends() string {
	pn.friendsMu.RLock()
	defer pn.friendsMu.RUnlock()
	ids := make([]string, 0, len(pn.friends))
	for id := range pn.friends {
		ids = append(ids, id)
	}
	data, _ := json.Marshal(ids)
	return string(data)
}

// GetFriendPeerInfo returns FriendPeerInfo for a friend as JSON.
func (pn *P2PNode) GetFriendPeerInfo(peerID string) string {
	connected := pn.IsConnected(peerID)
	info := map[string]interface{}{
		"peerID":    peerID,
		"connected": connected,
	}
	data, _ := json.Marshal(info)
	return string(data)
}

// SetFocusedPeer sets a single peer as the current focus for priority discovery.
func (pn *P2PNode) SetFocusedPeer(peerID string) {
	if pn.discovery != nil {
		pn.discovery.setFocusedPeer(peerID)
	}
}

// ClearFocusedPeer clears the focused peer.
func (pn *P2PNode) ClearFocusedPeer() {
	if pn.discovery != nil {
		pn.discovery.clearFocusedPeer()
	}
}

// ---------------------------------------------------------------------------
// Config & State
// ---------------------------------------------------------------------------

// GetConfig returns config as JSON.
func (pn *P2PNode) GetConfig() string {
	pn.mu.RLock()
	defer pn.mu.RUnlock()
	return pn.cfg.ToJSON()
}

// SetConfigJSON replaces the node configuration from JSON.
func (pn *P2PNode) SetConfigJSON(configJSON string) error {
	cfg, err := ConfigFromJSON(configJSON)
	if err != nil {
		return err
	}
	pn.mu.Lock()
	pn.cfg = cfg
	pn.mu.Unlock()
	return pn.node.SetConfig(cfg)
}

// SetMeteredMode toggles metered/battery-saving mode.
func (pn *P2PNode) SetMeteredMode(metered bool) {
	pn.node.SetMeteredMode(metered)
}

// IsMetered returns whether the node is in metered mode.
func (pn *P2PNode) IsMetered() bool {
	return pn.node.IsMetered()
}

// SetExternalIP sets the external IP hint.
func (pn *P2PNode) SetExternalIP(ip string) {
	pn.node.SetExternalIP(ip)
}

// IsAminoHibernating returns whether Amino DHT is hibernated.
func (pn *P2PNode) IsAminoHibernating() bool {
	return pn.node.IsAminoHibernating()
}

// IsDeepIdle returns deep idle status.
func (pn *P2PNode) IsDeepIdle() bool {
	return pn.node.IsDeepIdle()
}

// RecordNetworkProgress records that network progress was made.
func (pn *P2PNode) RecordNetworkProgress() {
	pn.node.RecordNetworkProgress()
}

// IsProgressStale returns whether no progress was recorded recently.
func (pn *P2PNode) IsProgressStale() bool {
	return pn.node.IsProgressStale()
}

// ---------------------------------------------------------------------------
// Peer cache
// ---------------------------------------------------------------------------

// ExportPeerCache exports cached peer addresses.
func (pn *P2PNode) ExportPeerCache() string {
	return pn.node.ExportPeerCache()
}

// ImportPeerCache restores cached peer addresses.
func (pn *P2PNode) ImportPeerCache(jsonCache string) string {
	return pn.node.ImportPeerCache(jsonCache)
}

// ---------------------------------------------------------------------------
// Internal helpers
// ---------------------------------------------------------------------------

// getHost returns the libp2p host (for managers).
func (pn *P2PNode) getHost() host.Host {
	return pn.node.host
}

// getContext returns the P2PNode context.
func (pn *P2PNode) getContext() context.Context {
	return pn.ctx
}

// getFriendPeerIDs returns friend peer.IDs.
func (pn *P2PNode) getFriendPeerIDs() []peer.ID {
	pn.friendsMu.RLock()
	defer pn.friendsMu.RUnlock()
	var ids []peer.ID
	for pidStr := range pn.friends {
		pid, err := peer.Decode(pidStr)
		if err == nil {
			ids = append(ids, pid)
		}
	}
	return ids
}

// getSubscribedTopicNames returns subscribed topic names.
func (pn *P2PNode) getSubscribedTopicNames() []string {
	if pn.topics == nil {
		return nil
	}
	return pn.topics.getSubscribedNames()
}

// getAminoDHT returns the Amino DHT reference.
func (pn *P2PNode) getAminoDHT() *dht.IpfsDHT {
	return pn.aminoDHT
}

// setAminoHibernating sets the amino hibernation state.
func (pn *P2PNode) setAminoHibernating(hibernating bool) {
	pn.node.mu.Lock()
	pn.node.aminoHibernating = hibernating
	pn.node.mu.Unlock()
	if hibernating {
		LogInfo(ComponentDHT, "amino DHT entering hibernation")
	} else {
		LogInfo(ComponentDHT, "amino DHT waking from hibernation")
	}
}

// connectionCount returns the number of active connections.
func (pn *P2PNode) connectionCount() int {
	return len(pn.node.host.Network().Peers())
}

// lastProgressTime returns the last progress time.
func (pn *P2PNode) lastProgressTime() time.Time {
	pn.node.mu.RLock()
	defer pn.node.mu.RUnlock()
	return pn.node.lastProgress
}

// -------------------------------------------------------------------
// Circuit Relay v2 helpers
// -------------------------------------------------------------------

// SetRelayNodes configures the list of relay multiaddrs (JSON array string).
func (pn *P2PNode) SetRelayNodes(nodesJSON string) error {
	var nodes []string
	if err := json.Unmarshal([]byte(nodesJSON), &nodes); err != nil {
		return err
	}
	pn.relayMu.Lock()
	pn.relayNodes = nodes
	for _, n := range nodes {
		if _, ok := pn.relayStatus[n]; !ok {
			pn.relayStatus[n] = map[string]interface{}{
				"configured": true,
				"reachable":  false,
				"reserved":   false,
			}
		}
	}
	pn.relayMu.Unlock()
	if pn.relayDiscovery != nil {
		pn.relayDiscovery.AddStatic(nodes)
	}
	return nil
}

// GetRelayNodes returns configured relay nodes as JSON array.
func (pn *P2PNode) GetRelayNodes() string {
	pn.relayMu.RLock()
	defer pn.relayMu.RUnlock()
	data, _ := json.Marshal(pn.relayNodes)
	return string(data)
}

// GetRelayStatus returns a JSON object describing relay configuration,
// reachability and reservation status.
func (pn *P2PNode) GetRelayStatus() string {
	pn.relayMu.RLock()
	defer pn.relayMu.RUnlock()

	status := map[string]interface{}{
		"enabled":        pn.cfg != nil && pn.cfg.EnableRelay,
		"relayNodes":     pn.relayNodes,
		"reservations":   pn.relayStatus,
		"lastUpdated":    time.Now().Unix(),
	}
	if pn.relayDiscovery != nil {
		status["discovery"] = pn.relayDiscovery.StatusJSON()
	}
	data, _ := json.Marshal(status)
	return string(data)
}

// StartRelayReservations begins periodic reservation attempts on configured relays.
func (pn *P2PNode) StartRelayReservations() {
	if pn.relayCancel != nil {
		pn.relayCancel()
	}
	ctx, cancel := context.WithCancel(pn.ctx)
	pn.relayMu.Lock()
	pn.relayCancel = cancel
	pn.relayMu.Unlock()

	go func() {
		for {
			pn.tryReserveRelays()
			select {
			case <-ctx.Done():
				return
			case <-time.After(2 * time.Minute):
			}
		}
	}()
}

// StopRelayReservations stops the reservation loop.
func (pn *P2PNode) StopRelayReservations() {
	pn.relayMu.Lock()
	if pn.relayCancel != nil {
		pn.relayCancel()
		pn.relayCancel = nil
	}
	pn.relayMu.Unlock()
}

func (pn *P2PNode) tryReserveRelays() {
	pn.relayMu.RLock()
	nodes := append([]string{}, pn.relayNodes...)
	pn.relayMu.RUnlock()

	for _, nodeAddr := range nodes {
		maddr, err := ma.NewMultiaddr(nodeAddr)
		if err != nil {
			pn.updateRelayStatus(nodeAddr, false, false, 0, err.Error())
			continue
		}
		ai, err := peer.AddrInfoFromP2pAddr(maddr)
		if err != nil {
			pn.updateRelayStatus(nodeAddr, false, false, 0, err.Error())
			continue
		}
		// Attempt reservation. Reachability is derived from the error status:
		// CONNECTION_FAILED means the relay could not be reached at all.
		ctx, cancel := context.WithTimeout(pn.ctx, 15*time.Second)
		res, err := relayclient.Reserve(ctx, pn.node.host, *ai)
		cancel()
		if err != nil {
			reachable := true
			if re, ok := err.(relayclient.ReservationError); ok && int(re.Status) == 203 {
				reachable = false
			}
			pn.updateRelayStatus(nodeAddr, reachable, false, 0, err.Error())
			continue
		}
		expiresAt := int64(0)
		if res != nil {
			expiresAt = res.Expiration.Unix()
		}
		pn.updateRelayStatus(nodeAddr, true, true, expiresAt, "")
	}
}

func (pn *P2PNode) updateRelayStatus(nodeAddr string, reachable, reserved bool, expiresAt int64, errMsg string) {
	pn.relayMu.Lock()
	defer pn.relayMu.Unlock()
	if pn.relayStatus[nodeAddr] == nil {
		pn.relayStatus[nodeAddr] = map[string]interface{}{}
	}
	pn.relayStatus[nodeAddr]["reachable"] = reachable
	pn.relayStatus[nodeAddr]["reserved"] = reserved
	pn.relayStatus[nodeAddr]["lastAttempt"] = time.Now().Unix()
	if expiresAt > 0 {
		pn.relayStatus[nodeAddr]["expiresAt"] = expiresAt
	}
	if errMsg != "" {
		pn.relayStatus[nodeAddr]["lastError"] = errMsg
	} else {
		pn.relayStatus[nodeAddr]["lastSuccess"] = time.Now().Unix()
		delete(pn.relayStatus[nodeAddr], "lastError")
	}
}

// ===========================================================================
// Android API compatibility aliases (for Kotlin callers).
// ===========================================================================

func (pn *P2PNode) SetFocusPeer(peerID string) {
	pn.focusPeerMu.Lock()
	pn.focusPeerID = peerID
	pn.focusPeerMu.Unlock()
	if pn.discovery != nil {
		pn.discovery.setFocusedPeer(peerID)
	}
	if pn.connPrio != nil {
		pn.connPrio.markFriend(peerID)
	}
}

func (pn *P2PNode) ClearFocusPeer() {
	pn.focusPeerMu.Lock()
	pn.focusPeerID = ""
	pn.focusPeerMu.Unlock()
	if pn.discovery != nil {
		pn.discovery.clearFocusedPeer()
	}
}

func (pn *P2PNode) SetFocusTopic(topicID string) {
	pn.focusTopicMu.Lock()
	pn.focusTopicID = topicID
	pn.focusTopicMu.Unlock()
}

func (pn *P2PNode) ClearFocusTopic() {
	pn.focusTopicMu.Lock()
	pn.focusTopicID = ""
	pn.focusTopicMu.Unlock()
}

func (pn *P2PNode) SetFriendPeers(friendsJson string) {
	var peers []string
	if err := json.Unmarshal([]byte(friendsJson), &peers); err != nil {
		return
	}
	if pn.connPrio != nil {
		for _, p := range peers {
			pn.connPrio.markFriend(p)
		}
	}
	pn.friendsMu.Lock()
	if pn.friends == nil {
		pn.friends = map[string]bool{}
	}
	for k := range pn.friends {
		pn.friends[k] = false
	}
	for _, p := range peers {
		pn.friends[p] = true
	}
	pn.friendsMu.Unlock()
}

func (pn *P2PNode) SetActiveTopics(topicsJson string) {
	pn.activeTopicsMu.Lock()
	pn.activeTopics = topicsJson
	pn.activeTopicsMu.Unlock()
}

func (pn *P2PNode) GetLifecycleStatus() string {
	state := "unknown"
	age := ""
	if pn.lifecycle != nil {
		state = pn.lifecycle.getStateName()
		age = pn.lifecycle.getStateAge().String()
	}
	out := map[string]interface{}{
		"phase":   state,
		"age":     age,
		"started": pn.started,
	}
	b, _ := json.Marshal(out)
	return string(b)
}

func (pn *P2PNode) GetCurrentConfig() string {
	if pn.cfg == nil {
		return "{}"
	}
	b, err := json.Marshal(pn.cfg)
	if err != nil {
		return "{}"
	}
	return string(b)
}

func (pn *P2PNode) SetCustomConfig(configJson string) error {
	cfg, err := ConfigFromJSON(configJson)
	if err != nil {
		return err
	}
	pn.mu.Lock()
	pn.cfg = cfg
	pn.mu.Unlock()
	if pn.node != nil {
		return pn.node.SetConfig(cfg)
	}
	return nil
}

func (pn *P2PNode) GetDiscoveryStatus() string {
	out := map[string]interface{}{
		"started": pn.started,
	}
	if pn.aminoDHT != nil {
		out["amino"] = "running"
	}
	if pn.appDHT != nil {
		out["appDHT"] = "running"
	}
	b, _ := json.Marshal(out)
	return string(b)
}

func (pn *P2PNode) GetDailyBandwidthCache() string {
	if pn.bandwidth == nil {
		return "{}"
	}
	st := pn.bandwidth.GetStats()
	out := map[string]interface{}{
		"dailyIn":  st.DailyIn,
		"dailyOut": st.DailyOut,
		"date":     time.Now().Format("2006-01-02"),
	}
	b, _ := json.Marshal(out)
	return string(b)
}
