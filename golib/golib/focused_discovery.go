package golib

import (
	"context"
	"fmt"
	"sync"
	"time"

	"github.com/libp2p/go-libp2p/core/peer"
)

// ---------------------------------------------------------------------------
// FocusedDiscoveryEngine — priority-based peer discovery.
// ---------------------------------------------------------------------------

// FocusedDiscoveryEngine performs multi-phase discovery, prioritising friends
// and topic peers before general DHT walking.
type FocusedDiscoveryEngine struct {
	mu   sync.RWMutex
	pn   *P2PNode
	ctx  context.Context
	stop context.CancelFunc

	focusedPeer string // optional single peer to focus on

	// Cycle timing
	cycleCount  int
	lastCycle   time.Time
	phaseLabel  string
}

// newFocusedDiscoveryEngine creates a new discovery engine.
func newFocusedDiscoveryEngine(pn *P2PNode) *FocusedDiscoveryEngine {
	return &FocusedDiscoveryEngine{
		pn: pn,
	}
}

// start begins the discovery loop.
func (fde *FocusedDiscoveryEngine) start(ctx context.Context) {
	fde.mu.Lock()
	defer fde.mu.Unlock()

	ctx, cancel := context.WithCancel(ctx)
	fde.ctx = ctx
	fde.stop = cancel

	go fde.loop()
}

// stopEngine stops the discovery loop.
func (fde *FocusedDiscoveryEngine) stopEngine() {
	fde.mu.Lock()
	defer fde.mu.Unlock()
	if fde.stop != nil {
		fde.stop()
	}
}

// setFocusedPeer sets a single peer as discovery focus.
func (fde *FocusedDiscoveryEngine) setFocusedPeer(peerID string) {
	fde.mu.Lock()
	defer fde.mu.Unlock()
	fde.focusedPeer = peerID
	LogInfo(ComponentDiscovery, "focused on peer: "+TruncatePeerID(peerID))
}

// clearFocusedPeer removes the focus.
func (fde *FocusedDiscoveryEngine) clearFocusedPeer() {
	fde.mu.Lock()
	defer fde.mu.Unlock()
	fde.focusedPeer = ""
}

// loop is the main discovery cycle.
func (fde *FocusedDiscoveryEngine) loop() {
	// Start with a short initial delay.
	select {
	case <-time.After(5 * time.Second):
	case <-fde.ctx.Done():
		return
	}

	for {
		interval := fde.cycleInterval()
		select {
		case <-time.After(interval):
			fde.runCycle()
		case <-fde.ctx.Done():
			return
		}
	}
}

// cycleInterval returns the interval between discovery cycles, adapting
// based on network state.
func (fde *FocusedDiscoveryEngine) cycleInterval() time.Duration {
	fde.mu.RLock()
	defer fde.mu.RUnlock()

	connCount := fde.pn.connectionCount()
	cfg := fde.pn.cfg

	// Very few connections — discover aggressively.
	if connCount < int(cfg.MinConnections) {
		return 10 * time.Second
	}
	// Normal range — moderate.
	if connCount < int(cfg.MaxConnections/2) {
		return 30 * time.Second
	}
	// Many connections — slow down.
	return 60 * time.Second
}

// runCycle executes one full discovery cycle through all phases.
func (fde *FocusedDiscoveryEngine) runCycle() {
	fde.mu.Lock()
	fde.cycleCount++
	cycle := fde.cycleCount
	fde.lastCycle = time.Now()
	fde.mu.Unlock()

	LogDebug(ComponentDiscovery, fmt.Sprintf("discovery cycle #%d", cycle))

	// Phase 1: Focused peer (if set).
	fde.mu.RLock()
	focused := fde.focusedPeer
	fde.mu.RUnlock()
	if focused != "" {
		fde.phaseFocused(focused)
	}

	// Phase 2: Friends.
	fde.phaseFriends()

	// Phase 3: Topic peers.
	fde.phaseTopics()

	// Phase 4: Evaluate Amino hibernation.
	fde.evaluateAminoHibernation()
}

// phaseFocused attempts to connect to the focused peer via DHT.
func (fde *FocusedDiscoveryEngine) phaseFocused(peerID string) {
	fde.setPhaseLabel("focused")
	if fde.pn.IsConnected(peerID) {
		return
	}

	LogDebug(ComponentDiscovery, "discovering focused peer: "+TruncatePeerID(peerID))
	pid, err := peer.Decode(peerID)
	if err != nil {
		return
	}

	// Try DHT lookup.
	if dht := fde.pn.getAminoDHT(); dht != nil {
		ctx, cancel := context.WithTimeout(fde.ctx, 15*time.Second)
		ai, err := dht.FindPeer(ctx, pid)
		cancel()
		if err == nil && len(ai.Addrs) > 0 {
			ctx2, cancel2 := context.WithTimeout(fde.ctx, 10*time.Second)
			_ = fde.pn.getHost().Connect(ctx2, ai)
			cancel2()
		}
	}
}

// phaseFriends ensures all friends are connected.
func (fde *FocusedDiscoveryEngine) phaseFriends() {
	fde.setPhaseLabel("friends")
	friends := fde.pn.getFriendPeerIDs()
	if len(friends) == 0 {
		return
	}

	for _, pid := range friends {
		if fde.pn.getHost().Network().Connectedness(pid) == 2 { // Connected
			continue
		}

		LogDebug(ComponentDiscovery, "discovering friend: "+TruncatePeerID(pid.String()))

		// Try direct connection from peerstore.
		ctx, cancel := context.WithTimeout(fde.ctx, 10*time.Second)
		err := fde.pn.getHost().Connect(ctx, peer.AddrInfo{ID: pid})
		cancel()
		if err == nil {
			continue
		}

		// Fallback: DHT lookup.
		if dht := fde.pn.getAminoDHT(); dht != nil {
			ctx2, cancel2 := context.WithTimeout(fde.ctx, 15*time.Second)
			ai, err := dht.FindPeer(ctx2, pid)
			cancel2()
			if err == nil && len(ai.Addrs) > 0 {
				ctx3, cancel3 := context.WithTimeout(fde.ctx, 10*time.Second)
				_ = fde.pn.getHost().Connect(ctx3, ai)
				cancel3()
			}
		}
	}
}

// phaseTopics triggers topic-level discovery.
func (fde *FocusedDiscoveryEngine) phaseTopics() {
	fde.setPhaseLabel("topics")
	if fde.pn.topics == nil {
		return
	}
	fde.pn.topics.discoverAllTopics()
}

// evaluateAminoHibernation checks whether the Amino DHT should hibernate
// (when we have enough app-DHT connections and no pending discoveries).
func (fde *FocusedDiscoveryEngine) evaluateAminoHibernation() {
	fde.setPhaseLabel("amino_eval")

	pn := fde.pn
	cfg := pn.cfg
	connCount := pn.connectionCount()

	// If we have a healthy number of connections and no focused peer, hibernate Amino.
	shouldHibernate := connCount >= int(cfg.MinConnections) &&
		fde.focusedPeer == "" &&
		pn.connPrio.connectedFriends() >= len(pn.getFriendPeerIDs()) &&
		!pn.IsProgressStale()

	if shouldHibernate && !pn.IsAminoHibernating() {
		pn.setAminoHibernating(true)
		LogInfo(ComponentDiscovery, "amino DHT hibernating — sufficient connections")
	} else if !shouldHibernate && pn.IsAminoHibernating() {
		pn.setAminoHibernating(false)
		LogInfo(ComponentDiscovery, "amino DHT waking — connections needed")
	}
}

// setPhaseLabel sets the current phase for debugging.
func (fde *FocusedDiscoveryEngine) setPhaseLabel(label string) {
	fde.mu.Lock()
	defer fde.mu.Unlock()
	fde.phaseLabel = label
}
