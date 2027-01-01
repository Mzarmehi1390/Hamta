package golib

import (
	"fmt"
	"sort"
	"sync"
	"time"

	"github.com/libp2p/go-libp2p/core/host"
	"github.com/libp2p/go-libp2p/core/network"
	"github.com/libp2p/go-libp2p/core/peer"
)

// ---------------------------------------------------------------------------
// ConnectionPriorityManager — manages connection priorities and trimming.
// ---------------------------------------------------------------------------

// connectionPriority defines priority levels for connections.
type connectionPriority int

const (
	priorityFriend   connectionPriority = 100
	priorityTopic    connectionPriority = 50
	priorityBootstrap connectionPriority = 20
	priorityGeneral  connectionPriority = 10
)

// peerPriority holds priority info for a single peer.
type peerPriority struct {
	id         peer.ID
	priority   connectionPriority
	lastActive time.Time
	topics     map[string]bool // topics this peer shares
	isFriend   bool
}

// ConnectionPriorityManager manages peer connection priorities and eviction.
type ConnectionPriorityManager struct {
	mu       sync.RWMutex
	host     host.Host
	cfg      *P2PConfig
	peers    map[peer.ID]*peerPriority
	maxConns int
}

// newConnectionPriorityManager creates a new priority manager.
func newConnectionPriorityManager(h host.Host, cfg *P2PConfig) *ConnectionPriorityManager {
	maxConns := int(cfg.MaxConnections)
	if maxConns <= 0 {
		maxConns = 100
	}
	return &ConnectionPriorityManager{
		host:     h,
		cfg:      cfg,
		peers:    make(map[peer.ID]*peerPriority),
		maxConns: maxConns,
	}
}

// onConnectionChanged handles connect/disconnect events.
func (cpm *ConnectionPriorityManager) onConnectionChanged(peerID string, connected bool) {
	pid, err := peer.Decode(peerID)
	if err != nil {
		return
	}

	cpm.mu.Lock()
	defer cpm.mu.Unlock()

	if connected {
		if _, exists := cpm.peers[pid]; !exists {
			cpm.peers[pid] = &peerPriority{
				id:         pid,
				priority:   priorityGeneral,
				lastActive: time.Now(),
				topics:     make(map[string]bool),
			}
		}
		cpm.peers[pid].lastActive = time.Now()
	} else {
		delete(cpm.peers, pid)
	}

	// Check if we need to trim.
	if connected && len(cpm.peers) > cpm.maxConns {
		go cpm.trimConnections()
	}
}

// markFriend marks a peer as a friend (highest priority).
func (cpm *ConnectionPriorityManager) markFriend(peerID string) {
	pid, err := peer.Decode(peerID)
	if err != nil {
		return
	}
	cpm.mu.Lock()
	defer cpm.mu.Unlock()
	if pp, exists := cpm.peers[pid]; exists {
		pp.isFriend = true
		pp.priority = priorityFriend
	}
}

// unmarkFriend removes friend status.
func (cpm *ConnectionPriorityManager) unmarkFriend(peerID string) {
	pid, err := peer.Decode(peerID)
	if err != nil {
		return
	}
	cpm.mu.Lock()
	defer cpm.mu.Unlock()
	if pp, exists := cpm.peers[pid]; exists {
		pp.isFriend = false
		pp.priority = priorityGeneral
	}
}

// addTopicPeer records that a peer shares a topic with us.
func (cpm *ConnectionPriorityManager) addTopicPeer(peerID, topic string) {
	pid, err := peer.Decode(peerID)
	if err != nil {
		return
	}
	cpm.mu.Lock()
	defer cpm.mu.Unlock()
	if pp, exists := cpm.peers[pid]; exists {
		pp.topics[topic] = true
		if !pp.isFriend && pp.priority < priorityTopic {
			pp.priority = priorityTopic
		}
	}
}

// removeTopicPeer removes topic association.
func (cpm *ConnectionPriorityManager) removeTopicPeer(peerID, topic string) {
	pid, err := peer.Decode(peerID)
	if err != nil {
		return
	}
	cpm.mu.Lock()
	defer cpm.mu.Unlock()
	if pp, exists := cpm.peers[pid]; exists {
		delete(pp.topics, topic)
		if len(pp.topics) == 0 && !pp.isFriend {
			pp.priority = priorityGeneral
		}
	}
}

// recordActivity updates the last active time for a peer.
func (cpm *ConnectionPriorityManager) recordActivity(peerID string) {
	pid, err := peer.Decode(peerID)
	if err != nil {
		return
	}
	cpm.mu.Lock()
	defer cpm.mu.Unlock()
	if pp, exists := cpm.peers[pid]; exists {
		pp.lastActive = time.Now()
	}
}

// getPriority returns the priority for a peer.
func (cpm *ConnectionPriorityManager) getPriority(peerID string) connectionPriority {
	pid, err := peer.Decode(peerID)
	if err != nil {
		return priorityGeneral
	}
	cpm.mu.RLock()
	defer cpm.mu.RUnlock()
	if pp, exists := cpm.peers[pid]; exists {
		return pp.priority
	}
	return priorityGeneral
}

// trimConnections evicts the lowest-priority connections.
func (cpm *ConnectionPriorityManager) trimConnections() {
	cpm.mu.RLock()
	if len(cpm.peers) <= cpm.maxConns {
		cpm.mu.RUnlock()
		return
	}

	// Collect all peers sorted by priority (ascending) then last active (oldest first).
	type scored struct {
		id       peer.ID
		priority connectionPriority
		lastAct  time.Time
	}
	var candidates []scored
	for _, pp := range cpm.peers {
		candidates = append(candidates, scored{pp.id, pp.priority, pp.lastActive})
	}
	cpm.mu.RUnlock()

	sort.Slice(candidates, func(i, j int) bool {
		if candidates[i].priority != candidates[j].priority {
			return candidates[i].priority < candidates[j].priority
		}
		return candidates[i].lastAct.Before(candidates[j].lastAct)
	})

	// Trim down to maxConns.
	toEvict := len(candidates) - cpm.maxConns
	if toEvict <= 0 {
		return
	}

	for i := 0; i < toEvict && i < len(candidates); i++ {
		pid := candidates[i].id
		if candidates[i].priority >= priorityFriend {
			continue // Never evict friends.
		}
		err := cpm.host.Network().ClosePeer(pid)
		if err != nil {
			LogDebug(ComponentConnMgr, "trim failed for "+TruncatePeerID(pid.String())+": "+err.Error())
		} else {
			LogDebug(ComponentConnMgr, "trimmed peer "+TruncatePeerID(pid.String()))
		}
	}
}

// getConnectionSummary returns a summary of connections by priority.
func (cpm *ConnectionPriorityManager) getConnectionSummary() map[string]int {
	cpm.mu.RLock()
	defer cpm.mu.RUnlock()

	summary := map[string]int{
		"friends":   0,
		"topics":    0,
		"bootstrap": 0,
		"general":   0,
		"total":     len(cpm.peers),
	}
	for _, pp := range cpm.peers {
		switch {
		case pp.priority >= priorityFriend:
			summary["friends"]++
		case pp.priority >= priorityTopic:
			summary["topics"]++
		case pp.priority >= priorityBootstrap:
			summary["bootstrap"]++
		default:
			summary["general"]++
		}
	}
	return summary
}

// connectedCount returns total tracked connection count.
func (cpm *ConnectionPriorityManager) connectedCount() int {
	cpm.mu.RLock()
	defer cpm.mu.RUnlock()
	return len(cpm.peers)
}

// connectedFriends returns how many friends are connected.
func (cpm *ConnectionPriorityManager) connectedFriends() int {
	cpm.mu.RLock()
	defer cpm.mu.RUnlock()
	count := 0
	for _, pp := range cpm.peers {
		if pp.isFriend {
			count++
		}
	}
	return count
}

// statusString returns a brief human-readable status.
func (cpm *ConnectionPriorityManager) statusString() string {
	s := cpm.getConnectionSummary()
	return fmt.Sprintf("conns=%d (friends=%d topics=%d bootstrap=%d general=%d)",
		s["total"], s["friends"], s["topics"], s["bootstrap"], s["general"])
}

// isAboveHighWater returns whether we have more connections than the high watermark.
func (cpm *ConnectionPriorityManager) isAboveHighWater() bool {
	cpm.mu.RLock()
	defer cpm.mu.RUnlock()
	return len(cpm.peers) > cpm.maxConns

}

// isNearLowWater returns whether we're close to the low watermark.
func (cpm *ConnectionPriorityManager) isNearLowWater() bool {
	cpm.mu.RLock()
	defer cpm.mu.RUnlock()
	lowWater := int(cpm.cfg.MinConnections)
	if lowWater <= 0 {
		lowWater = 10
	}
	return len(cpm.peers) <= lowWater+5
}

// peerConnectedness returns the network.Connectedness for a peer.
func (cpm *ConnectionPriorityManager) peerConnectedness(peerID string) network.Connectedness {
	pid, err := peer.Decode(peerID)
	if err != nil {
		return network.NotConnected
	}
	return cpm.host.Network().Connectedness(pid)
}
