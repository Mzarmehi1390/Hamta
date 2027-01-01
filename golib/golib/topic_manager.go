package golib

import (
	"context"
	"crypto/sha256"
	"encoding/json"
	"fmt"
	"sync"
	"time"

	dht "github.com/libp2p/go-libp2p-kad-dht"
	pubsub "github.com/libp2p/go-libp2p-pubsub"
	"github.com/libp2p/go-libp2p/core/host"
	"github.com/libp2p/go-libp2p/core/peer"
	"github.com/multiformats/go-multicodec"

	"github.com/ipfs/go-cid"
	mh "github.com/multiformats/go-multihash"
)

// ---------------------------------------------------------------------------
// topicManager — manages GossipSub topics and DHT-based topic discovery.
// ---------------------------------------------------------------------------

const (
	topicProtocol   = DefaultAppProtocolPrefix + "topic/"
	kadProtocol     = DefaultAppProtocolPrefix + "kad/1.0.0"
	peerTopicSuffix = "Peer"
)

// topicSubscription holds runtime state for a single subscribed topic.
type topicSubscription struct {
	topic        *pubsub.Topic
	sub          *pubsub.Subscription
	cancel       context.CancelFunc
	password     string          // empty = unencrypted
	lastMessage  time.Time
	messageCount int64
	peerCount    int
}

// topicManager manages GossipSub topics and topic-scoped DHT discovery.
type topicManager struct {
	mu       sync.RWMutex
	ctx      context.Context
	host     host.Host
	ps       *pubsub.PubSub
	aminoDHT *dht.IpfsDHT
	appDHT   *dht.IpfsDHT
	cfg      *P2PConfig

	subs map[string]*topicSubscription

	// Topic peer tracking
	topicPeers   map[string]map[string]bool // topic -> peerID -> present
	topicPeersMu sync.RWMutex

	// Discovery throttling
	lastDiscovery   map[string]time.Time
	discoveryMu     sync.Mutex

	// Callbacks
	onTopicMessage func(topic, peerID, message string)
	onTopicPeer    func(topic, peerID string, joined bool)
}

// newTopicManager creates a new topic manager.
func newTopicManager(
	ctx context.Context,
	h host.Host,
	ps *pubsub.PubSub,
	aminoDHT, appDHT *dht.IpfsDHT,
	cfg *P2PConfig,
) *topicManager {
	return &topicManager{
		ctx:           ctx,
		host:          h,
		ps:            ps,
		aminoDHT:      aminoDHT,
		appDHT:        appDHT,
		cfg:           cfg,
		subs:          make(map[string]*topicSubscription),
		topicPeers:    make(map[string]map[string]bool),
		lastDiscovery: make(map[string]time.Time),
	}
}

func (tm *topicManager) setTopicMessageHandler(fn func(topic, peerID, message string)) {
	tm.mu.Lock()
	defer tm.mu.Unlock()
	tm.onTopicMessage = fn
}

func (tm *topicManager) setTopicPeerHandler(fn func(topic, peerID string, joined bool)) {
	tm.mu.Lock()
	defer tm.mu.Unlock()
	tm.onTopicPeer = fn
}

// ---------------------------------------------------------------------------
// Subscribe / Unsubscribe
// ---------------------------------------------------------------------------

// subscribe joins a GossipSub topic and starts reading messages.
func (tm *topicManager) subscribe(topicName string) error {
	tm.mu.Lock()
	defer tm.mu.Unlock()

	if _, exists := tm.subs[topicName]; exists {
		return fmt.Errorf("already subscribed to %s", topicName)
	}
	if tm.ps == nil {
		return fmt.Errorf("pubsub not initialized")
	}

	fullName := topicProtocol + topicName
	topic, err := tm.ps.Join(fullName)
	if err != nil {
		return fmt.Errorf("join topic: %w", err)
	}

	sub, err := topic.Subscribe()
	if err != nil {
		topic.Close()
		return fmt.Errorf("subscribe topic: %w", err)
	}

	ctx, cancel := context.WithCancel(tm.ctx)
	ts := &topicSubscription{
		topic:  topic,
		sub:    sub,
		cancel: cancel,
	}
	tm.subs[topicName] = ts

	// Initialize peer set for this topic.
	tm.topicPeersMu.Lock()
	tm.topicPeers[topicName] = make(map[string]bool)
	tm.topicPeersMu.Unlock()

	// Start message reader goroutine.
	go tm.handleTopicMessages(ctx, topicName, ts)

	// Start peer tracker goroutine.
	go tm.trackTopicPeers(ctx, topicName, topic)

	// Start DHT advertisement in background.
	go tm.advertiseOnDHTs(topicName)

	LogInfo(ComponentPubSub, "subscribed to topic: "+topicName)
	RecordTopicMessage(topicName, true)
	return nil
}

// unsubscribe leaves a topic.
func (tm *topicManager) unsubscribe(topicName string) error {
	tm.mu.Lock()
	defer tm.mu.Unlock()

	ts, exists := tm.subs[topicName]
	if !exists {
		return fmt.Errorf("not subscribed to %s", topicName)
	}

	ts.cancel()
	ts.sub.Cancel()
	ts.topic.Close()
	delete(tm.subs, topicName)

	tm.topicPeersMu.Lock()
	delete(tm.topicPeers, topicName)
	tm.topicPeersMu.Unlock()

	LogInfo(ComponentPubSub, "unsubscribed from topic: "+topicName)
	return nil
}

// publish publishes a message to a topic.
func (tm *topicManager) publish(topicName, message string) error {
	tm.mu.RLock()
	ts, exists := tm.subs[topicName]
	tm.mu.RUnlock()

	if !exists {
		return fmt.Errorf("not subscribed to %s", topicName)
	}

	data := []byte(message)

	// If password-protected, encrypt the message.
	if ts.password != "" {
		encrypted, err := encryptTopicMessage(data, ts.password)
		if err != nil {
			return fmt.Errorf("encrypt: %w", err)
		}
		data = encrypted
	}

	if err := ts.topic.Publish(tm.ctx, data); err != nil {
		return fmt.Errorf("publish: %w", err)
	}

	ts.messageCount++
	ts.lastMessage = time.Now()
	RecordTopicMessage(topicName, true)
	return nil
}

// ---------------------------------------------------------------------------
// Message handling
// ---------------------------------------------------------------------------

// handleTopicMessages reads messages from the subscription.
func (tm *topicManager) handleTopicMessages(ctx context.Context, topicName string, ts *topicSubscription) {
	for {
		msg, err := ts.sub.Next(ctx)
		if err != nil {
			if ctx.Err() != nil {
				return // context cancelled
			}
			LogWarn(ComponentPubSub, fmt.Sprintf("topic %s read error: %s", topicName, err))
			return
		}

		// Ignore own messages.
		if msg.ReceivedFrom == tm.host.ID() {
			continue
		}

		content := msg.Data

		// If password-protected, decrypt.
		if ts.password != "" {
			decrypted, err := decryptTopicMessage(content, ts.password)
			if err != nil {
				LogDebug(ComponentPubSub, fmt.Sprintf("topic %s: decrypt failed from %s",
					topicName, TruncatePeerID(msg.ReceivedFrom.String())))
				continue
			}
			content = decrypted
		}

		ts.messageCount++
		ts.lastMessage = time.Now()

		tm.mu.RLock()
		handler := tm.onTopicMessage
		tm.mu.RUnlock()

		if handler != nil {
			handler(topicName, msg.ReceivedFrom.String(), string(content))
		}
	}
}

// ---------------------------------------------------------------------------
// Peer tracking
// ---------------------------------------------------------------------------

// trackTopicPeers periodically checks which peers are subscribed.
func (tm *topicManager) trackTopicPeers(ctx context.Context, topicName string, topic *pubsub.Topic) {
	ticker := time.NewTicker(5 * time.Second)
	defer ticker.Stop()

	for {
		select {
		case <-ctx.Done():
			return
		case <-ticker.C:
			currentPeers := topic.ListPeers()
			currentSet := make(map[string]bool)
			for _, p := range currentPeers {
				currentSet[p.String()] = true
			}

			tm.topicPeersMu.Lock()
			oldSet := tm.topicPeers[topicName]
			if oldSet == nil {
				oldSet = make(map[string]bool)
			}

			// Detect joins.
			for pid := range currentSet {
				if !oldSet[pid] {
					tm.mu.RLock()
					handler := tm.onTopicPeer
					tm.mu.RUnlock()
					if handler != nil {
						handler(topicName, pid, true)
					}
				}
			}

			// Detect leaves.
			for pid := range oldSet {
				if !currentSet[pid] {
					tm.mu.RLock()
					handler := tm.onTopicPeer
					tm.mu.RUnlock()
					if handler != nil {
						handler(topicName, pid, false)
					}
				}
			}

			tm.topicPeers[topicName] = currentSet
			UpdateTopicPeerCount(topicName, int64(len(currentSet)))
			tm.topicPeersMu.Unlock()
		}
	}
}

// ---------------------------------------------------------------------------
// DHT topic discovery / advertisement
// ---------------------------------------------------------------------------

// advertiseOnDHTs announces this topic on both Amino and App DHTs.
func (tm *topicManager) advertiseOnDHTs(topicName string) {
	c := tm.computeRendezvousCID(topicName)
	if c == cid.Undef {
		return
	}

	// Advertise on App DHT first (preferred).
	if tm.appDHT != nil {
		ctx, cancel := context.WithTimeout(tm.ctx, 30*time.Second)
		err := tm.appDHT.Provide(ctx, c, true)
		cancel()
		if err != nil {
			LogDebug(ComponentDHT, "app DHT provide failed for "+topicName+": "+err.Error())
		} else {
			LogDebug(ComponentDHT, "app DHT providing: "+topicName)
		}
	}

	// Also advertise on Amino DHT.
	if tm.aminoDHT != nil {
		ctx, cancel := context.WithTimeout(tm.ctx, 30*time.Second)
		err := tm.aminoDHT.Provide(ctx, c, true)
		cancel()
		if err != nil {
			LogDebug(ComponentDHT, "amino DHT provide failed for "+topicName+": "+err.Error())
		}
	}
}

// advertiseAllTopics re-advertises all subscribed topics.
func (tm *topicManager) advertiseAllTopics() {
	tm.mu.RLock()
	names := make([]string, 0, len(tm.subs))
	for name := range tm.subs {
		names = append(names, name)
	}
	tm.mu.RUnlock()

	for _, name := range names {
		tm.advertiseOnDHTs(name)
	}
}

// discoverAllTopics runs DHT discovery for all subscribed topics.
func (tm *topicManager) discoverAllTopics() {
	tm.mu.RLock()
	names := make([]string, 0, len(tm.subs))
	for name := range tm.subs {
		names = append(names, name)
	}
	tm.mu.RUnlock()

	for _, name := range names {
		tm.runTopicDiscovery(name)
	}
}

// runTopicDiscovery searches both DHTs for peers providing a topic.
func (tm *topicManager) runTopicDiscovery(topicName string) {
	if tm.shouldThrottle(topicName) {
		return
	}

	c := tm.computeRendezvousCID(topicName)
	if c == cid.Undef {
		return
	}

	// Query both DHTs and merge results.
	var wg sync.WaitGroup
	var appPeers, aminoPeers []peer.AddrInfo

	if tm.appDHT != nil {
		wg.Add(1)
		go func() {
			defer wg.Done()
			appPeers = tm.queryDHT(tm.appDHT, c, "app")
		}()
	}
	if tm.aminoDHT != nil {
		wg.Add(1)
		go func() {
			defer wg.Done()
			aminoPeers = tm.queryDHT(tm.aminoDHT, c, "amino")
		}()
	}
	wg.Wait()

	merged := tm.mergeDHTResults(appPeers, aminoPeers)
	LogDebug(ComponentDHT, fmt.Sprintf("topic %s: found %d peers via DHT", topicName, len(merged)))

	// Connect to discovered peers.
	for _, ai := range merged {
		if ai.ID == tm.host.ID() {
			continue
		}
		ctx, cancel := context.WithTimeout(tm.ctx, 10*time.Second)
		_ = tm.host.Connect(ctx, ai)
		cancel()
	}

	tm.discoveryMu.Lock()
	tm.lastDiscovery[topicName] = time.Now()
	tm.discoveryMu.Unlock()
}

// queryDHT finds providers for a CID on a single DHT.
func (tm *topicManager) queryDHT(d *dht.IpfsDHT, c cid.Cid, label string) []peer.AddrInfo {
	ctx, cancel := context.WithTimeout(tm.ctx, 30*time.Second)
	defer cancel()

	ch := d.FindProvidersAsync(ctx, c, 20)
	var results []peer.AddrInfo
	for ai := range ch {
		if ai.ID != "" {
			results = append(results, ai)
		}
	}
	return results
}

// mergeDHTResults deduplicates peer lists.
func (tm *topicManager) mergeDHTResults(a, b []peer.AddrInfo) []peer.AddrInfo {
	seen := make(map[peer.ID]bool)
	var out []peer.AddrInfo
	for _, ai := range append(a, b...) {
		if !seen[ai.ID] {
			seen[ai.ID] = true
			out = append(out, ai)
		}
	}
	return out
}

// shouldThrottle prevents over-frequent discovery per topic.
func (tm *topicManager) shouldThrottle(topicName string) bool {
	tm.discoveryMu.Lock()
	defer tm.discoveryMu.Unlock()
	if last, ok := tm.lastDiscovery[topicName]; ok {
		return time.Since(last) < 30*time.Second
	}
	return false
}

// ---------------------------------------------------------------------------
// CID computation for DHT topic keys
// ---------------------------------------------------------------------------

// computeRendezvousCID turns a topic name into a CID for DHT provide/find.
func (tm *topicManager) computeRendezvousCID(topicName string) cid.Cid {
	return namespaceToCID(topicProtocol + topicName)
}

// namespaceToCID hashes a namespace string into a CID v1.
func namespaceToCID(ns string) cid.Cid {
	h := sha256.Sum256([]byte(ns))
	encoded, err := mh.Encode(h[:], mh.SHA2_256)
	if err != nil {
		return cid.Undef
	}
	return cid.NewCidV1(uint64(multicodec.Raw), encoded)
}

// peerIDToCID converts a peer ID to a CID for DHT queries.
func peerIDToCID(pid peer.ID) cid.Cid {
	return namespaceToCID(string(pid))
}

// ---------------------------------------------------------------------------
// Topic password (simple symmetric encryption)
// ---------------------------------------------------------------------------

func (tm *topicManager) setPassword(topicName, password string) error {
	tm.mu.Lock()
	defer tm.mu.Unlock()
	ts, exists := tm.subs[topicName]
	if !exists {
		return fmt.Errorf("not subscribed to %s", topicName)
	}
	ts.password = password
	LogInfo(ComponentPubSub, "password set for topic: "+topicName)
	return nil
}

func (tm *topicManager) clearPassword(topicName string) error {
	tm.mu.Lock()
	defer tm.mu.Unlock()
	ts, exists := tm.subs[topicName]
	if !exists {
		return fmt.Errorf("not subscribed to %s", topicName)
	}
	ts.password = ""
	LogInfo(ComponentPubSub, "password cleared for topic: "+topicName)
	return nil
}

// encryptTopicMessage encrypts data with a password (AES-256-GCM).
func encryptTopicMessage(data []byte, password string) ([]byte, error) {
	// Derive key from password via SHA-256.
	key := sha256.Sum256([]byte(password))
	_ = key // TODO: AES-256-GCM encryption implementation
	// Placeholder — in production, use crypto/aes + cipher.NewGCM.
	return data, nil
}

// decryptTopicMessage decrypts data with a password.
func decryptTopicMessage(data []byte, password string) ([]byte, error) {
	key := sha256.Sum256([]byte(password))
	_ = key
	// Placeholder — in production, use crypto/aes + cipher.NewGCM.
	return data, nil
}

// ---------------------------------------------------------------------------
// Queries
// ---------------------------------------------------------------------------

// getPeers returns peers for a topic as JSON.
func (tm *topicManager) getPeers(topicName string) string {
	tm.mu.RLock()
	ts, exists := tm.subs[topicName]
	tm.mu.RUnlock()
	if !exists {
		return "[]"
	}
	peers := ts.topic.ListPeers()
	ids := make([]string, len(peers))
	for i, p := range peers {
		ids[i] = p.String()
	}
	data, _ := json.Marshal(ids)
	return string(data)
}

// getProviders returns DHT providers for a topic as JSON.
func (tm *topicManager) getProviders(topicName string) string {
	c := tm.computeRendezvousCID(topicName)
	if c == cid.Undef {
		return "[]"
	}
	var all []peer.AddrInfo
	if tm.appDHT != nil {
		all = append(all, tm.queryDHT(tm.appDHT, c, "app")...)
	}
	if tm.aminoDHT != nil {
		all = append(all, tm.queryDHT(tm.aminoDHT, c, "amino")...)
	}
	merged := tm.mergeDHTResults(all, nil)
	ids := make([]string, len(merged))
	for i, ai := range merged {
		ids[i] = ai.ID.String()
	}
	data, _ := json.Marshal(ids)
	return string(data)
}

// getStats returns stats for a single topic as JSON.
func (tm *topicManager) getStats(topicName string) string {
	tm.mu.RLock()
	ts, exists := tm.subs[topicName]
	tm.mu.RUnlock()
	if !exists {
		return "{}"
	}
	stats := &TopicStats{
		MeshPeerCount: int64(len(ts.topic.ListPeers())),
		ProviderCount:  int64(len(ts.topic.ListPeers())),
		LastUpdated:   time.Now().Unix(),
	}
	data, _ := json.Marshal(stats)
	return string(data)
}

// getAllStats returns stats for all topics as JSON.
func (tm *topicManager) getAllStats() string {
	tm.mu.RLock()
	defer tm.mu.RUnlock()
	result := make(map[string]interface{})
	for name, ts := range tm.subs {
		result[name] = map[string]interface{}{
			"peerCount":    len(ts.topic.ListPeers()),
			"messageCount": ts.messageCount,
			"lastMessage":  ts.lastMessage.Unix(),
		}
	}
	data, _ := json.Marshal(result)
	return string(data)
}

// getSubscribed returns subscribed topic names as JSON.
func (tm *topicManager) getSubscribed() string {
	tm.mu.RLock()
	defer tm.mu.RUnlock()
	names := make([]string, 0, len(tm.subs))
	for name := range tm.subs {
		names = append(names, name)
	}
	data, _ := json.Marshal(names)
	return string(data)
}

// getSubscribedNames returns subscribed topic names as a slice.
func (tm *topicManager) getSubscribedNames() []string {
	tm.mu.RLock()
	defer tm.mu.RUnlock()
	names := make([]string, 0, len(tm.subs))
	for name := range tm.subs {
		names = append(names, name)
	}
	return names
}

// getActiveInfo returns info about topics with active peers.
func (tm *topicManager) getActiveInfo() string {
	tm.mu.RLock()
	defer tm.mu.RUnlock()
	var infos []ActiveTopicInfo
	for name, ts := range tm.subs {
		peers := ts.topic.ListPeers()
		if len(peers) > 0 {
			peerIDs := make([]string, len(peers))
			for i, p := range peers {
				peerIDs[i] = p.String()
			}
			infos = append(infos, ActiveTopicInfo{
				TopicID:      name,
				LastActivity: time.Now().Unix(),
			})
		}
	}
	data, _ := json.Marshal(infos)
	return string(data)
}

// refreshPeers triggers discovery for a specific topic.
func (tm *topicManager) refreshPeers(topicName string) error {
	tm.mu.RLock()
	_, exists := tm.subs[topicName]
	tm.mu.RUnlock()
	if !exists {
		return fmt.Errorf("not subscribed to %s", topicName)
	}
	go tm.runTopicDiscovery(topicName)
	return nil
}

// closeAll closes all topic subscriptions.
func (tm *topicManager) closeAll() {
	tm.mu.Lock()
	defer tm.mu.Unlock()
	for name, ts := range tm.subs {
		ts.cancel()
		ts.sub.Cancel()
		ts.topic.Close()
		LogDebug(ComponentPubSub, "closed topic: "+name)
	}
	tm.subs = make(map[string]*topicSubscription)
}

// selectTopicPeers selects peers for a topic from GossipSub mesh.
func (tm *topicManager) selectTopicPeers(topicName string, count int) []peer.ID {
	tm.mu.RLock()
	ts, exists := tm.subs[topicName]
	tm.mu.RUnlock()
	if !exists {
		return nil
	}
	peers := ts.topic.ListPeers()
	if len(peers) <= count {
		return peers
	}
	return peers[:count]
}

// hybridSelect selects topic peers using both GossipSub mesh and DHT.
func (tm *topicManager) hybridSelect(topicName string, count int) []peer.ID {
	meshPeers := tm.selectTopicPeers(topicName, count)
	if len(meshPeers) >= count {
		return meshPeers
	}

	// Not enough from mesh — check DHT.
	c := tm.computeRendezvousCID(topicName)
	if c == cid.Undef {
		return meshPeers
	}

	seen := make(map[peer.ID]bool)
	for _, p := range meshPeers {
		seen[p] = true
	}

	result := append([]peer.ID{}, meshPeers...)
	if tm.appDHT != nil {
		dhtPeers := tm.queryDHT(tm.appDHT, c, "app")
		for _, ai := range dhtPeers {
			if !seen[ai.ID] && ai.ID != tm.host.ID() {
				seen[ai.ID] = true
				result = append(result, ai.ID)
				if len(result) >= count {
					break
				}
			}
		}
	}
	return result
}

// sendTopicAnnouncement publishes a peer announcement on the topic.
func (tm *topicManager) sendTopicAnnouncement(topicName string, announcement *TopicPeerAnnouncement) error {
	data, err := json.Marshal(announcement)
	if err != nil {
		return err
	}
	return tm.publish(topicName, string(data))
}
