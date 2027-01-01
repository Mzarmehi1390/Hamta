package golib

import (
	"encoding/json"
	"sync"
	"time"
)

// ---------------------------------------------------------------------------
// StatsAggregator — periodic stats logging.
// ---------------------------------------------------------------------------

// StatsAggregator collects and logs aggregated network statistics.
type StatsAggregator struct {
	// opaque — internal fields only
}

var (
	globalStats *statsState
	statsOnce   sync.Once
)

type statsState struct {
	mu           sync.Mutex
	running      bool
	stopCh       chan struct{}
	connCount    int64
	peerConns    int64
	peerDisconns int64
	topicStats   map[string]*TopicLogStats
	observedAddrs map[string]int
}

// initStats creates the global stats state.
func initStats() {
	statsOnce.Do(func() {
		globalStats = &statsState{
			topicStats:    make(map[string]*TopicLogStats),
			observedAddrs: make(map[string]int),
			stopCh:        make(chan struct{}),
		}
	})
}

// StartStatsAggregator starts a background goroutine that logs aggregated stats
// at regular intervals. Safe to call multiple times.
func StartStatsAggregator() {
	initStats()
	globalStats.mu.Lock()
	defer globalStats.mu.Unlock()

	if globalStats.running {
		return
	}
	globalStats.running = true
	globalStats.stopCh = make(chan struct{})

	go func() {
		ticker := time.NewTicker(60 * time.Second)
		defer ticker.Stop()
		for {
			select {
			case <-ticker.C:
				logAggregatedStats()
			case <-globalStats.stopCh:
				return
			}
		}
	}()
}

// StopStatsAggregator stops the background stats aggregator.
func StopStatsAggregator() {
	initStats()
	globalStats.mu.Lock()
	defer globalStats.mu.Unlock()

	if !globalStats.running {
		return
	}
	globalStats.running = false
	close(globalStats.stopCh)
}

// RecordPeerConnected increments the peer connection counter.
func RecordPeerConnected() {
	initStats()
	globalStats.mu.Lock()
	defer globalStats.mu.Unlock()
	globalStats.connCount++
	globalStats.peerConns++
}

// RecordPeerDisconnected decrements the peer connection counter.
func RecordPeerDisconnected() {
	initStats()
	globalStats.mu.Lock()
	defer globalStats.mu.Unlock()
	if globalStats.connCount > 0 {
		globalStats.connCount--
	}
	globalStats.peerDisconns++
}

// RecordTopicMessage records a sent or received message for a topic.
func RecordTopicMessage(topic string, sent bool) {
	initStats()
	globalStats.mu.Lock()
	defer globalStats.mu.Unlock()

	ts, ok := globalStats.topicStats[topic]
	if !ok {
		ts = &TopicLogStats{}
		globalStats.topicStats[topic] = ts
	}
	if sent {
		ts.MsgSent++
	} else {
		ts.MsgReceived++
	}
}

// UpdateTopicPeerCount updates the cached peer count for a topic.
func UpdateTopicPeerCount(topic string, count int64) {
	initStats()
	globalStats.mu.Lock()
	defer globalStats.mu.Unlock()

	ts, ok := globalStats.topicStats[topic]
	if !ok {
		ts = &TopicLogStats{}
		globalStats.topicStats[topic] = ts
	}
	ts.PeerCount = count
}

// RecordAddrObserved records an observed external address. Returns true if
// the address is new.
func RecordAddrObserved(addr string) bool {
	initStats()
	globalStats.mu.Lock()
	defer globalStats.mu.Unlock()

	_, existed := globalStats.observedAddrs[addr]
	globalStats.observedAddrs[addr]++
	return !existed
}

// logAggregatedStats writes a summary log entry.
func logAggregatedStats() {
	initStats()
	globalStats.mu.Lock()
	conns := globalStats.connCount
	topics := len(globalStats.topicStats)
	globalStats.mu.Unlock()

	LogInfo(ComponentNode, formatAggregatedStats(conns, int64(topics)))
}

func formatAggregatedStats(conns, topics int64) string {
	b, _ := json.Marshal(map[string]int64{
		"connections": conns,
		"topics":      topics,
	})
	return string(b)
}

// startOfDay returns the start of the day for the given time (UTC).
func startOfDay(t time.Time) time.Time {
	t = t.UTC()
	return time.Date(t.Year(), t.Month(), t.Day(), 0, 0, 0, 0, time.UTC)
}
