package golib

import (
	"context"
	"encoding/json"
	"sync"
	"time"

	relayclient "github.com/libp2p/go-libp2p/p2p/protocol/circuitv2/client"

	"github.com/libp2p/go-libp2p/core/host"
	"github.com/libp2p/go-libp2p/core/peer"
	ma "github.com/multiformats/go-multiaddr"
)

// RelayCandidate is a discovered and validated relay.
type RelayCandidate struct {
	AddrInfo  peer.AddrInfo
	LastOK    time.Time
	Failures  int
	LatencyMs int64
}

// RelayDiscoveryManager discovers and validates Circuit Relay v2 candidates.
type RelayDiscoveryManager struct {
	mu         sync.RWMutex
	host       host.Host
	cfgRelays  []string
	candidates map[peer.ID]*RelayCandidate
	validated  map[peer.ID]bool
	ctx        context.Context
	cancel     context.CancelFunc
}

// NewRelayDiscoveryManager creates a manager. PeerSource returns current candidates.
func NewRelayDiscoveryManager(ctx context.Context, cfgRelays []string) (*RelayDiscoveryManager, func(context.Context, int) <-chan peer.AddrInfo) {
	c, cancel := context.WithCancel(ctx)
	m := &RelayDiscoveryManager{
		cfgRelays:  append([]string{}, cfgRelays...),
		candidates:  make(map[peer.ID]*RelayCandidate),
		validated:   make(map[peer.ID]bool),
		ctx:         c,
		cancel:      cancel,
	}
	ps := func(pctx context.Context, num int) <-chan peer.AddrInfo {
		ch := make(chan peer.AddrInfo, 64)
		go func() {
			defer close(ch)
			m.mu.RLock()
			for _, cnd := range m.candidates {
				if m.validated[cnd.AddrInfo.ID] {
					select {
					case ch <- cnd.AddrInfo:
					case <-pctx.Done():
						return
					}
				}
			}
			m.mu.RUnlock()
		}()
		return ch
	}
	return m, ps
}

// SetHost attaches the libp2p host.
func (m *RelayDiscoveryManager) SetHost(h host.Host) {
	m.mu.Lock()
	m.host = h
	m.mu.Unlock()
}

// Stop cancels discovery.
func (m *RelayDiscoveryManager) Stop() {
	if m.cancel != nil {
		m.cancel()
	}
}

// AddStatic adds configured relay multiaddrs as candidates (unvalidated).
func (m *RelayDiscoveryManager) AddStatic(addrs []string) {
	for _, r := range addrs {
		maddr, err := ma.NewMultiaddr(r)
		if err != nil {
			continue
		}
		ai, err := peer.AddrInfoFromP2pAddr(maddr)
		if err != nil {
			continue
		}
		m.mu.Lock()
		if _, ok := m.candidates[ai.ID]; !ok {
			m.candidates[ai.ID] = &RelayCandidate{AddrInfo: *ai}
		}
		m.mu.Unlock()
	}
}

// Validate attempts a reservation on a candidate. Returns true on success.
func (m *RelayDiscoveryManager) Validate(ctx context.Context, ai peer.AddrInfo) bool {
	m.mu.RLock()
	h := m.host
	m.mu.RUnlock()
	if h == nil {
		return false
	}
	cctx, cancel := context.WithTimeout(ctx, 15*time.Second)
	defer cancel()
	start := time.Now()
	_, err := relayclient.Reserve(cctx, h, ai)
	lat := time.Since(start).Milliseconds()
	m.mu.Lock()
	defer m.mu.Unlock()
	cand, ok := m.candidates[ai.ID]
	if !ok {
		cand = &RelayCandidate{AddrInfo: ai}
		m.candidates[ai.ID] = cand
	}
	cand.LatencyMs = lat
	if err != nil {
		cand.Failures++
		m.validated[ai.ID] = false
		return false
	}
	cand.LastOK = time.Now()
	cand.Failures = 0
	m.validated[ai.ID] = true
	return true
}

// RunDiscovery periodically validates configured + persisted candidates.
func (m *RelayDiscoveryManager) RunDiscovery(ctx context.Context) {
	m.AddStatic(m.cfgRelays)
	ticker := time.NewTicker(2 * time.Minute)
	defer ticker.Stop()
	// initial pass
	m.discoverOnce(ctx)
	for {
		select {
		case <-ctx.Done():
			return
		case <-ticker.C:
			m.discoverOnce(ctx)
		}
	}
}

func (m *RelayDiscoveryManager) discoverOnce(ctx context.Context) {
	m.mu.RLock()
	var list []peer.AddrInfo
	for _, c := range m.candidates {
		list = append(list, c.AddrInfo)
	}
	m.mu.RUnlock()
	for _, ai := range list {
		m.Validate(ctx, ai)
	}
}

// ValidatedCount returns number of validated relays.
func (m *RelayDiscoveryManager) ValidatedCount() int {
	m.mu.RLock()
	defer m.mu.RUnlock()
	n := 0
	for _, v := range m.validated {
		if v {
			n++
		}
	}
	return n
}

// StatusJSON returns relay discovery status.
func (m *RelayDiscoveryManager) StatusJSON() string {
	m.mu.RLock()
	defer m.mu.RUnlock()
	out := map[string]interface{}{
		"candidates": len(m.candidates),
		"validated":  0,
	}
	v := 0
	for _, ok := range m.validated {
		if ok {
			v++
		}
	}
	out["validated"] = v
	b, _ := marshalJSON(out)
	return string(b)
}

func marshalJSON(v interface{}) ([]byte, error) {
	return json.Marshal(v)
}
