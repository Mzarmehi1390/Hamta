package golib

import (
	"encoding/json"
	"fmt"
	"strings"
	"sync"
	"time"

	"github.com/libp2p/go-libp2p/core/peer"
	ma "github.com/multiformats/go-multiaddr"
)

// ---------------------------------------------------------------------------
// selfAddressBook — tracks this node's observed external addresses.
// ---------------------------------------------------------------------------

// addrSource indicates where an address observation came from.
type addrSource int

const (
	addrSourceRelay     addrSource = iota
	addrSourceDHT
	addrSourceIdentify
	addrSourceBootstrap
)

func (s addrSource) String() string {
	switch s {
	case addrSourceRelay:
		return "relay"
	case addrSourceDHT:
		return "dht"
	case addrSourceIdentify:
		return "identify"
	case addrSourceBootstrap:
		return "bootstrap"
	default:
		return "unknown"
	}
}

// addrWithSource pairs a multiaddr with its observation source and timing.
type addrWithSource struct {
	Addr     ma.Multiaddr
	Source   addrSource
	FirstSeen time.Time
	LastSeen  time.Time
	Count    int
}

// selfAddressBook stores observed external addresses for this node.
type selfAddressBook struct {
	mu    sync.RWMutex
	addrs map[string]*addrWithSource // key is addr.String()
}

// newSelfAddressBook creates an empty self address book.
func newSelfAddressBook() *selfAddressBook {
	return &selfAddressBook{
		addrs: make(map[string]*addrWithSource),
	}
}

// recordObservation records an observed address. Called when remote peers
// report our address back to us (e.g. via identify protocol).
func (b *selfAddressBook) recordObservation(addr ma.Multiaddr, source addrSource) {
	b.mu.Lock()
	defer b.mu.Unlock()

	key := addr.String()
	now := time.Now()

	if existing, ok := b.addrs[key]; ok {
		existing.LastSeen = now
		existing.Count++
		if source > existing.Source {
			existing.Source = source
		}
	} else {
		b.addrs[key] = &addrWithSource{
			Addr:      addr,
			Source:    source,
			FirstSeen: now,
			LastSeen:  now,
			Count:     1,
		}
	}
}

// getAll returns all observed addresses.
func (b *selfAddressBook) getAll() []ma.Multiaddr {
	b.mu.RLock()
	defer b.mu.RUnlock()

	result := make([]ma.Multiaddr, 0, len(b.addrs))
	for _, a := range b.addrs {
		result = append(result, a.Addr)
	}
	return result
}

// getAllMultiaddrs returns all addresses as a JSON array of strings.
func (b *selfAddressBook) getAllMultiaddrs() string {
	addrs := b.getAll()
	strs := multiaddrsToStrings(addrs)
	data, _ := json.Marshal(strs)
	return string(data)
}

// getBestAddress returns the most frequently observed public address.
func (b *selfAddressBook) getBestAddress() string {
	b.mu.RLock()
	defer b.mu.RUnlock()

	var best *addrWithSource
	for _, a := range b.addrs {
		if !isPublicAddress(a.Addr.String()) {
			continue
		}
		if best == nil || a.Count > best.Count {
			best = a
		}
	}
	if best != nil {
		return best.Addr.String()
	}
	return ""
}

// count returns the number of observed addresses.
func (b *selfAddressBook) count() int {
	b.mu.RLock()
	defer b.mu.RUnlock()
	return len(b.addrs)
}

// pruneStale removes addresses not seen within the given duration.
func (b *selfAddressBook) pruneStale(maxAge time.Duration) {
	b.mu.Lock()
	defer b.mu.Unlock()

	cutoff := time.Now().Add(-maxAge)
	for key, a := range b.addrs {
		if a.LastSeen.Before(cutoff) {
			delete(b.addrs, key)
		}
	}
}

// clear removes all entries.
func (b *selfAddressBook) clear() {
	b.mu.Lock()
	defer b.mu.Unlock()
	b.addrs = make(map[string]*addrWithSource)
}

// restoreFromCache restores addresses from a JSON cache.
func (b *selfAddressBook) restoreFromCache(jsonCache string) {
	var addrs []string
	if err := json.Unmarshal([]byte(jsonCache), &addrs); err != nil {
		return
	}
	for _, s := range addrs {
		maddr, err := ma.NewMultiaddr(s)
		if err == nil {
			b.recordObservation(maddr, addrSourceBootstrap)
		}
	}
}

// statusString returns a human-readable status.
func (b *selfAddressBook) statusString() string {
	b.mu.RLock()
	defer b.mu.RUnlock()

	public := 0
	for _, a := range b.addrs {
		if isPublicAddress(a.Addr.String()) {
			public++
		}
	}
	return fmt.Sprintf("%d addresses (%d public)", len(b.addrs), public)
}

// ---------------------------------------------------------------------------
// peerAddressBook — tracks known addresses for remote peers.
// ---------------------------------------------------------------------------

// peerAddrEntry holds addresses for a single remote peer.
type peerAddrEntry struct {
	PeerID  peer.ID
	Addrs   []ma.Multiaddr
	Source  addrSource
	Updated time.Time
}

// peerAddressBook stores addresses for remote peers.
type peerAddressBook struct {
	mu       sync.RWMutex
	peers    map[peer.ID]*peerAddrEntry
	onChange PeerAddressUpdateCallback
}

// newPeerAddressBook creates an empty peer address book.
func newPeerAddressBook() *peerAddressBook {
	return &peerAddressBook{
		peers: make(map[peer.ID]*peerAddrEntry),
	}
}

// setOnChange registers a callback invoked when any peer's addresses change.
func (b *peerAddressBook) setOnChange(cb PeerAddressUpdateCallback) {
	b.mu.Lock()
	defer b.mu.Unlock()
	b.onChange = cb
}

// addAddresses adds or updates addresses for a peer.
func (b *peerAddressBook) addAddresses(peerID peer.ID, addrs []ma.Multiaddr, source addrSource) {
	b.mu.Lock()
	defer b.mu.Unlock()

	entry, ok := b.peers[peerID]
	if !ok {
		entry = &peerAddrEntry{PeerID: peerID}
		b.peers[peerID] = entry
	}

	entry.Addrs = addrs
	entry.Source = source
	entry.Updated = time.Now()

	b.notifyChange(peerID)
}

// updateAddresses replaces addresses for a peer.
func (b *peerAddressBook) updateAddresses(peerID peer.ID, addrs []ma.Multiaddr) {
	b.addAddresses(peerID, addrs, addrSourceIdentify)
}

// getAddresses returns addresses for a peer as a comma-separated string.
func (b *peerAddressBook) getAddresses(peerID peer.ID) string {
	b.mu.RLock()
	defer b.mu.RUnlock()

	entry, ok := b.peers[peerID]
	if !ok {
		return ""
	}
	strs := multiaddrsToStrings(entry.Addrs)
	return strings.Join(strs, ",")
}

// getRawAddresses returns raw multiaddrs for a peer.
func (b *peerAddressBook) getRawAddresses(peerID peer.ID) []ma.Multiaddr {
	b.mu.RLock()
	defer b.mu.RUnlock()
	if entry, ok := b.peers[peerID]; ok {
		return entry.Addrs
	}
	return nil
}

// getRawMultiaddrs returns all addresses for a peer as strings.
func (b *peerAddressBook) getRawMultiaddrs(peerID peer.ID) []string {
	addrs := b.getRawAddresses(peerID)
	return multiaddrsToStrings(addrs)
}

// allPeers returns all known peer IDs.
func (b *peerAddressBook) allPeers() []peer.ID {
	b.mu.RLock()
	defer b.mu.RUnlock()

	ids := make([]peer.ID, 0, len(b.peers))
	for id := range b.peers {
		ids = append(ids, id)
	}
	return ids
}

// clearPeer removes all address entries for a peer.
func (b *peerAddressBook) clearPeer(peerID peer.ID) {
	b.mu.Lock()
	defer b.mu.Unlock()
	delete(b.peers, peerID)
}

// freshestSource returns the most recent source for a peer.
func (b *peerAddressBook) freshestSource(peerID peer.ID) addrSource {
	b.mu.RLock()
	defer b.mu.RUnlock()
	if entry, ok := b.peers[peerID]; ok {
		return entry.Source
	}
	return addrSourceRelay
}

// pruneStale removes entries not updated within duration.
func (b *peerAddressBook) pruneStale(maxAge time.Duration) {
	b.mu.Lock()
	defer b.mu.Unlock()

	cutoff := time.Now().Add(-maxAge)
	for id, entry := range b.peers {
		if entry.Updated.Before(cutoff) {
			delete(b.peers, id)
		}
	}
}

// notifyChange calls the onChange callback (lock must be held).
func (b *peerAddressBook) notifyChange(peerID peer.ID) {
	if b.onChange == nil {
		return
	}
	entry, ok := b.peers[peerID]
	if !ok {
		return
	}
	addrStr := strings.Join(multiaddrsToStrings(entry.Addrs), ",")
	// Call outside lock to avoid deadlocks — caller holds lock so we defer.
	cb := b.onChange
	go cb(peerID.String(), addrStr)
}
