package golib

import (
	"context"
	"encoding/json"
	"fmt"
	"sync"
	"time"

	"github.com/libp2p/go-libp2p/core/host"
	"github.com/libp2p/go-libp2p/core/network"
	"github.com/libp2p/go-libp2p/core/peer"
	"github.com/libp2p/go-libp2p/core/protocol"

	ma "github.com/multiformats/go-multiaddr"
)

// ---------------------------------------------------------------------------
// StreamHandler — handles a single direct-message stream with a peer.
// ---------------------------------------------------------------------------

const (
	streamProtocolID = protocol.ID(DefaultAppProtocolPrefix + "discovery/1.0.0")
)

// StreamHandler wraps a libp2p stream and provides message send/receive.
type StreamHandler struct {
	mu       sync.Mutex
	host     host.Host
	stream   network.Stream
	peerID   peer.ID
	closed   bool
	onMsg    MessageHandler
}

// newStreamHandler creates a StreamHandler for the given peer stream.
func newStreamHandler(h host.Host, s network.Stream, handler MessageHandler) *StreamHandler {
	sh := &StreamHandler{
		host:   h,
		stream: s,
		peerID: s.Conn().RemotePeer(),
		onMsg:  handler,
	}
	go sh.readLoop()
	return sh
}

// sendMessage writes a message to the stream.
func (sh *StreamHandler) sendMessage(content string) error {
	sh.mu.Lock()
	defer sh.mu.Unlock()

	if sh.closed {
		return fmt.Errorf("stream closed")
	}

	data := []byte(content + "\n")
	_, err := sh.stream.Write(data)
	if err != nil {
		LogWarn(ComponentStream, "write error: "+err.Error())
		return err
	}
	return nil
}

// readLoop reads incoming messages from the stream until it closes.
func (sh *StreamHandler) readLoop() {
	buf := make([]byte, 64*1024)
	for {
		n, err := sh.stream.Read(buf)
		if err != nil {
			sh.Close()
			return
		}
		if n > 0 && sh.onMsg != nil {
			msg := string(buf[:n])
			sh.onMsg.OnMessage(sh.peerID.String(), msg)
		}
	}
}

// Close closes the stream.
func (sh *StreamHandler) Close() {
	sh.mu.Lock()
	defer sh.mu.Unlock()

	if sh.closed {
		return
	}
	sh.closed = true
	if sh.stream != nil {
		sh.stream.Close()
	}
}

// ---------------------------------------------------------------------------
// Node — lower-level P2P node, wrapping a libp2p host.
// ---------------------------------------------------------------------------

// Node is the lower-level P2P node providing direct peer messaging, DHT, and
// connection management. P2PNode wraps this with topic/lifecycle features.
type Node struct {
	mu   sync.RWMutex
	host host.Host
	cfg  *P2PConfig

	ctx    context.Context
	cancel context.CancelFunc

	privateKeyBase64 string
	port             int64

	// Handlers
	msgHandler     MessageHandler
	connHandler    ConnectionHandler
	addrHandler    PeerAddressHandler

	// Internal components
	selfAddrs   *selfAddressBook
	peerAddrs   *peerAddressBook
	streams     map[peer.ID]*StreamHandler

	// State
	started           bool
	metered           bool
	aminoHibernating  bool
	lastProgress      time.Time
	externalIP        string
}

// NewNode creates a new Node with default configuration.
func NewNode(privateKeyBase64 string, port int64) (*Node, error) {
	return NewNodeWithConfig(privateKeyBase64, port, DefaultConfig())
}

// NewNodeWithConfig creates a new Node with the given P2P configuration.
func NewNodeWithConfig(privateKeyBase64 string, port int64, cfg *P2PConfig, relayPeerSource ...func(context.Context, int) <-chan peer.AddrInfo) (*Node, error) {
	if cfg == nil {
		cfg = DefaultConfig()
	}
	if err := cfg.Validate(); err != nil {
		return nil, fmt.Errorf("invalid config: %w", err)
	}

	ctx, cancel := context.WithCancel(context.Background())

	privKey, err := PrivateKeyFromBase64(privateKeyBase64)
	if err != nil {
		cancel()
		return nil, fmt.Errorf("invalid private key: %w", err)
	}

	var rps func(context.Context, int) <-chan peer.AddrInfo
	if len(relayPeerSource) > 0 {
		rps = relayPeerSource[0]
	}
	h, err := createLibp2pHost(ctx, privKey, port, cfg, rps)
	if err != nil {
		cancel()
		return nil, fmt.Errorf("failed to create host: %w", err)
	}

	n := &Node{
		host:             h,
		cfg:              cfg,
		ctx:              ctx,
		cancel:           cancel,
		privateKeyBase64: privateKeyBase64,
		port:             port,
		selfAddrs:        newSelfAddressBook(),
		peerAddrs:        newPeerAddressBook(),
		streams:          make(map[peer.ID]*StreamHandler),
		lastProgress:     time.Now(),
	}

	// Register stream handler for incoming direct messages.
	h.SetStreamHandler(streamProtocolID, func(s network.Stream) {
		n.mu.RLock()
		handler := n.msgHandler
		n.mu.RUnlock()
		sh := newStreamHandler(h, s, handler)
		n.mu.Lock()
		n.streams[s.Conn().RemotePeer()] = sh
		n.mu.Unlock()
	})

	// Register notify bundle for connection events.
	h.Network().Notify(&network.NotifyBundle{
		ConnectedF: func(net network.Network, conn network.Conn) {
			pid := conn.RemotePeer().String()
			RecordPeerConnected()
			n.mu.RLock()
			ch := n.connHandler
			n.mu.RUnlock()
			if ch != nil {
				ch.OnConnected(pid)
			}
		},
		DisconnectedF: func(net network.Network, conn network.Conn) {
			pid := conn.RemotePeer().String()
			RecordPeerDisconnected()
			n.mu.RLock()
			ch := n.connHandler
			n.mu.RUnlock()
			if ch != nil {
				ch.OnDisconnected(pid)
			}
			// Clean up stream handler.
			n.mu.Lock()
			if sh, ok := n.streams[conn.RemotePeer()]; ok {
				sh.Close()
				delete(n.streams, conn.RemotePeer())
			}
			n.mu.Unlock()
		},
	})

	LogInfo(ComponentNode, fmt.Sprintf("node created, peer ID: %s", h.ID()))
	return n, nil
}

// Start starts the node's networking.
func (n *Node) Start() error {
	n.mu.Lock()
	defer n.mu.Unlock()

	if n.started {
		return fmt.Errorf("node already started")
	}
	n.started = true

	LogInfo(ComponentNode, "node starting")

	// Bootstrap: connect to known peers.
	go n.bootstrapConnect()

	return nil
}

// Stop shuts down the node.
func (n *Node) Stop() error {
	n.mu.Lock()
	defer n.mu.Unlock()

	if !n.started {
		return nil
	}
	n.started = false

	LogInfo(ComponentNode, "node stopping")

	// Close all streams.
	for _, sh := range n.streams {
		sh.Close()
	}
	n.streams = make(map[peer.ID]*StreamHandler)

	n.cancel()
	return n.host.Close()
}

// ---------------------------------------------------------------------------
// Messaging
// ---------------------------------------------------------------------------

// SendMessage sends a direct message to a peer.
func (n *Node) SendMessage(peerID, content string) error {
	pid, err := peer.Decode(peerID)
	if err != nil {
		return fmt.Errorf("invalid peer ID: %w", err)
	}

	n.mu.RLock()
	sh, ok := n.streams[pid]
	n.mu.RUnlock()

	if ok {
		return sh.sendMessage(content)
	}

	// Open a new stream.
	s, err := n.host.NewStream(n.ctx, pid, streamProtocolID)
	if err != nil {
		return fmt.Errorf("error connecting to peer: %w", err)
	}

	n.mu.RLock()
	handler := n.msgHandler
	n.mu.RUnlock()

	sh = newStreamHandler(n.host, s, handler)
	n.mu.Lock()
	n.streams[pid] = sh
	n.mu.Unlock()

	return sh.sendMessage(content)
}

// ConnectAndSendMessage connects to a peer by multiaddr and sends a message.
func (n *Node) ConnectAndSendMessage(peerAddr, content string) error {
	maddr, err := ma.NewMultiaddr(peerAddr)
	if err != nil {
		return fmt.Errorf("invalid multiaddr: %w", err)
	}

	ai, err := peer.AddrInfoFromP2pAddr(maddr)
	if err != nil {
		return fmt.Errorf("invalid peer address: %w", err)
	}

	ctx, cancel := context.WithTimeout(n.ctx, secondsToDuration(n.cfg.DialTimeout))
	defer cancel()

	if err := n.host.Connect(ctx, *ai); err != nil {
		return fmt.Errorf("failed to connect: %w", err)
	}

	return n.SendMessage(ai.ID.String(), content)
}

// SetMessageHandler sets the direct message callback.
func (n *Node) SetMessageHandler(h MessageHandler) {
	n.mu.Lock()
	defer n.mu.Unlock()
	n.msgHandler = h
}

// SetConnectionHandler sets the connection event callback.
func (n *Node) SetConnectionHandler(h ConnectionHandler) {
	n.mu.Lock()
	defer n.mu.Unlock()
	n.connHandler = h
}

// SetPeerAddressHandler sets the peer address update callback.
func (n *Node) SetPeerAddressHandler(h PeerAddressHandler) {
	n.mu.Lock()
	defer n.mu.Unlock()
	n.addrHandler = h
	n.peerAddrs.setOnChange(func(peerID, addrs string) {
		h.OnPeerAddressUpdated(peerID, addrs)
	})
}

// ---------------------------------------------------------------------------
// Peer & Connection
// ---------------------------------------------------------------------------

// GetPeerID returns this node's peer ID.
func (n *Node) GetPeerID() string {
	return n.host.ID().String()
}

// ConnectToPeer connects to a peer by multiaddr string.
func (n *Node) ConnectToPeer(addr string) error {
	maddr, err := ma.NewMultiaddr(addr)
	if err != nil {
		return err
	}
	ai, err := peer.AddrInfoFromP2pAddr(maddr)
	if err != nil {
		return err
	}
	ctx, cancel := context.WithTimeout(n.ctx, secondsToDuration(n.cfg.DialTimeout))
	defer cancel()
	return n.host.Connect(ctx, *ai)
}

// ConnectToPeerByID connects using DHT to find the peer first.
func (n *Node) ConnectToPeerByID(peerID string) error {
	pid, err := peer.Decode(peerID)
	if err != nil {
		return err
	}
	ctx, cancel := context.WithTimeout(n.ctx, secondsToDuration(n.cfg.DHTFindTimeout))
	defer cancel()
	return n.host.Connect(ctx, peer.AddrInfo{ID: pid})
}

// Disconnect closes the connection to a peer.
func (n *Node) Disconnect(peerID string) error {
	pid, err := peer.Decode(peerID)
	if err != nil {
		return err
	}
	n.mu.Lock()
	if sh, ok := n.streams[pid]; ok {
		sh.Close()
		delete(n.streams, pid)
	}
	n.mu.Unlock()
	return n.host.Network().ClosePeer(pid)
}

// IsConnected returns whether we have an active connection to the peer.
func (n *Node) IsConnected(peerID string) bool {
	pid, err := peer.Decode(peerID)
	if err != nil {
		return false
	}
	return n.host.Network().Connectedness(pid) == network.Connected
}

// HasActiveStream returns whether there is an open stream to the peer.
func (n *Node) HasActiveStream(peerID string) bool {
	pid, err := peer.Decode(peerID)
	if err != nil {
		return false
	}
	n.mu.RLock()
	defer n.mu.RUnlock()
	_, ok := n.streams[pid]
	return ok
}

// GetConnectedPeers returns connected peer IDs as JSON.
func (n *Node) GetConnectedPeers() string {
	conns := n.host.Network().Peers()
	ids := make([]string, len(conns))
	for i, p := range conns {
		ids[i] = p.String()
	}
	data, _ := json.Marshal(ids)
	return string(data)
}

// FindPeer finds a peer in the DHT by peer ID.
func (n *Node) FindPeer(peerID string) (string, error) {
	pid, err := peer.Decode(peerID)
	if err != nil {
		return "", err
	}
	// For now, check local peerstore.
	addrs := n.host.Peerstore().Addrs(pid)
	strs := multiaddrsToStrings(addrs)
	data, _ := json.Marshal(strs)
	return string(data), nil
}

// FindPeerInfo returns detailed info for a peer as JSON.
func (n *Node) FindPeerInfo(peerID string) string {
	pid, err := peer.Decode(peerID)
	if err != nil {
		return "{}"
	}
	addrs := n.host.Peerstore().Addrs(pid)
	connected := n.host.Network().Connectedness(pid) == network.Connected

	info := map[string]interface{}{
		"peerID":    peerID,
		"addresses": multiaddrsToStrings(addrs),
		"connected": connected,
	}
	data, _ := json.Marshal(info)
	return string(data)
}

// GetPeerConnectionInfo returns detailed connection info for a peer as JSON.
func (n *Node) GetPeerConnectionInfo(peerID string) string {
	pid, err := peer.Decode(peerID)
	if err != nil {
		return "{}"
	}
	conns := n.host.Network().ConnsToPeer(pid)
	var connInfo []map[string]string
	for _, c := range conns {
		connInfo = append(connInfo, map[string]string{
			"localAddr":  c.LocalMultiaddr().String(),
			"remoteAddr": c.RemoteMultiaddr().String(),
			"direction":  c.Stat().Direction.String(),
		})
	}
	data, _ := json.Marshal(connInfo)
	return string(data)
}

// ---------------------------------------------------------------------------
// Network info
// ---------------------------------------------------------------------------

// GetMultiaddrs returns listen addresses as JSON.
func (n *Node) GetMultiaddrs() string {
	addrs := n.host.Addrs()
	strs := multiaddrsToStrings(addrs)
	data, _ := json.Marshal(strs)
	return string(data)
}

// GetAllMultiaddrs returns all known addresses (listen + observed) as JSON.
func (n *Node) GetAllMultiaddrs() string {
	listenAddrs := n.host.Addrs()
	observedAddrs := n.selfAddrs.getAll()

	all := make([]string, 0, len(listenAddrs)+len(observedAddrs))
	seen := make(map[string]bool)
	for _, a := range listenAddrs {
		s := a.String()
		if !seen[s] {
			seen[s] = true
			all = append(all, s)
		}
	}
	for _, a := range observedAddrs {
		s := a.String()
		if !seen[s] {
			seen[s] = true
			all = append(all, s)
		}
	}
	data, _ := json.Marshal(all)
	return string(data)
}

// GetMyPublicAddress returns the best-known public address.
func (n *Node) GetMyPublicAddress() string {
	return n.selfAddrs.getBestAddress()
}

// GetObservedAddresses returns observed addresses.
func (n *Node) GetObservedAddresses() string {
	return n.selfAddrs.getAllMultiaddrs()
}

// GetObservedPublicIP returns the best-known public IP.
func (n *Node) GetObservedPublicIP() string {
	best := n.selfAddrs.getBestAddress()
	if best == "" {
		return ""
	}
	return extractIPFromAddr(best)
}

// GetPublicAddresses returns only public listen addresses.
func (n *Node) GetPublicAddresses() string {
	addrs := n.host.Addrs()
	var public []string
	for _, a := range addrs {
		if isPublicAddress(a.String()) {
			public = append(public, a.String())
		}
	}
	data, _ := json.Marshal(public)
	return string(data)
}

// GetBandwidthStats returns bandwidth statistics as JSON.
func (n *Node) GetBandwidthStats() string {
	// Placeholder — actual stats come from BandwidthTracker in P2PNode.
	stats := &BandwidthStats{}
	data, _ := json.Marshal(stats)
	return string(data)
}

// GetKnownPeers returns all known peers from the peerstore as JSON.
func (n *Node) GetKnownPeers() string {
	peers := n.host.Peerstore().Peers()
	ids := make([]string, len(peers))
	for i, p := range peers {
		ids[i] = p.String()
	}
	data, _ := json.Marshal(ids)
	return string(data)
}

// GetDHTStatus returns DHT routing table status as JSON.
func (n *Node) GetDHTStatus() string {
	// Placeholder — populated by P2PNode which holds the DHT reference.
	return `{"status":"not_available"}`
}

// ---------------------------------------------------------------------------
// Config
// ---------------------------------------------------------------------------

// GetConfig returns the current P2PConfig.
func (n *Node) GetConfig() *P2PConfig {
	n.mu.RLock()
	defer n.mu.RUnlock()
	return n.cfg.Clone()
}

// SetConfig replaces the node's configuration.
func (n *Node) SetConfig(cfg *P2PConfig) error {
	if err := cfg.Validate(); err != nil {
		return err
	}
	n.mu.Lock()
	defer n.mu.Unlock()
	n.cfg = cfg.Clone()
	return nil
}

// SetMeteredMode toggles metered/battery-saving mode.
func (n *Node) SetMeteredMode(metered bool) {
	n.mu.Lock()
	defer n.mu.Unlock()
	n.metered = metered
	LogInfo(ComponentNode, fmt.Sprintf("metered mode: %v", metered))
}

// IsMetered returns whether the node is in metered mode.
func (n *Node) IsMetered() bool {
	n.mu.RLock()
	defer n.mu.RUnlock()
	return n.metered
}

// SetExternalIP sets a manually-specified external IP.
func (n *Node) SetExternalIP(ip string) {
	n.mu.Lock()
	defer n.mu.Unlock()
	n.externalIP = ip
}

// IsAminoHibernating returns whether the Amino DHT is hibernated.
func (n *Node) IsAminoHibernating() bool {
	n.mu.RLock()
	defer n.mu.RUnlock()
	return n.aminoHibernating
}

// IsDeepIdle returns whether the node is in deep idle / dormant state.
func (n *Node) IsDeepIdle() bool {
	n.mu.RLock()
	defer n.mu.RUnlock()
	return time.Since(n.lastProgress) > 5*time.Minute
}

// RecordNetworkProgress records that network progress was made.
func (n *Node) RecordNetworkProgress() {
	n.mu.Lock()
	defer n.mu.Unlock()
	n.lastProgress = time.Now()
}

// IsProgressStale returns true if no progress was recorded recently.
func (n *Node) IsProgressStale() bool {
	n.mu.RLock()
	defer n.mu.RUnlock()
	return time.Since(n.lastProgress) > 2*time.Minute
}

// ---------------------------------------------------------------------------
// DHT
// ---------------------------------------------------------------------------

// Announce announces this node on the DHT.
func (n *Node) Announce() error {
	LogInfo(ComponentDHT, "announcing on DHT")
	// Actual DHT announcement handled by P2PNode which holds DHT refs.
	return nil
}

// RefreshDHT triggers a DHT routing table refresh.
func (n *Node) RefreshDHT() error {
	LogInfo(ComponentDHT, "refreshing DHT")
	return nil
}

// SmallRandomWalk performs a short random walk on the DHT for discovery.
func (n *Node) SmallRandomWalk(count int64) {
	LogDebug(ComponentDHT, fmt.Sprintf("random walk (%d)", count))
}

// ---------------------------------------------------------------------------
// Peer cache
// ---------------------------------------------------------------------------

// ExportPeerCache exports connected peer addresses for persistence.
func (n *Node) ExportPeerCache() string {
	peers := n.host.Network().Peers()
	cache := make(map[string][]string)
	for _, pid := range peers {
		addrs := n.host.Peerstore().Addrs(pid)
		if len(addrs) > 0 {
			cache[pid.String()] = multiaddrsToStrings(addrs)
		}
	}
	data, _ := json.Marshal(cache)
	return string(data)
}

// ImportPeerCache restores peer addresses from a previously exported cache.
func (n *Node) ImportPeerCache(jsonCache string) string {
	var cache map[string][]string
	if err := json.Unmarshal([]byte(jsonCache), &cache); err != nil {
		return `{"error":"` + err.Error() + `"}`
	}

	restored := 0
	for pidStr, addrs := range cache {
		pid, err := peer.Decode(pidStr)
		if err != nil {
			continue
		}
		var maddrs []ma.Multiaddr
		for _, s := range addrs {
			maddr, err := ma.NewMultiaddr(s)
			if err == nil {
				maddrs = append(maddrs, maddr)
			}
		}
		if len(maddrs) > 0 {
			n.host.Peerstore().AddAddrs(pid, maddrs, time.Hour)
			restored++
		}
	}

	result := map[string]int{"restored": restored}
	data, _ := json.Marshal(result)
	return string(data)
}

// ---------------------------------------------------------------------------
// Bootstrap
// ---------------------------------------------------------------------------

func (n *Node) bootstrapConnect() {
	peers := getBootstrapPeers()
	LogInfo(ComponentBootstrap, fmt.Sprintf("connecting to %d bootstrap peers", len(peers)))

	for _, ai := range peers {
		ctx, cancel := context.WithTimeout(n.ctx, secondsToDuration(n.cfg.DialTimeout))
		if err := n.host.Connect(ctx, ai); err != nil {
			LogDebug(ComponentBootstrap, "failed to connect to "+ai.ID.String()+": "+err.Error())
		} else {
			LogInfo(ComponentBootstrap, "bootstrap_complete: connected to "+ai.ID.String())
		}
		cancel()
	}
}
