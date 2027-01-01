package golib

import (
	"context"
	"encoding/json"
	"sync"
	"time"
)

// ---------------------------------------------------------------------------
// BandwidthTracker — tracks network bandwidth usage over time.
// ---------------------------------------------------------------------------

// bandwidthSample is a single timestamped measurement.
type bandwidthSample struct {
	timestamp time.Time
	bytesIn   int64
	bytesOut  int64
}

// BandwidthTracker collects network bandwidth samples and computes stats.
type BandwidthTracker struct {
	mu        sync.RWMutex
	samples   []bandwidthSample
	maxAge    time.Duration
	ticker    *time.Ticker
	cancel    context.CancelFunc

	// Running totals
	totalIn   int64
	totalOut  int64

	// Daily cache
	dailyIn   int64
	dailyOut  int64
	dayStart  time.Time
}

// newBandwidthTracker creates a new tracker.
func newBandwidthTracker() *BandwidthTracker {
	return &BandwidthTracker{
		maxAge:   24 * time.Hour,
		dayStart: startOfDay(time.Now()),
	}
}

// start begins periodic sample collection.
func (bt *BandwidthTracker) start(ctx context.Context) {
	ctx, cancel := context.WithCancel(ctx)
	bt.cancel = cancel
	bt.ticker = time.NewTicker(10 * time.Second)

	go func() {
		for {
			select {
			case <-bt.ticker.C:
				bt.collectSamples()
			case <-ctx.Done():
				bt.ticker.Stop()
				return
			}
		}
	}()
}

// stop halts sample collection.
func (bt *BandwidthTracker) stop() {
	if bt.cancel != nil {
		bt.cancel()
	}
}

// addSample records a bandwidth measurement.
func (bt *BandwidthTracker) addSample(bytesIn, bytesOut int64) {
	bt.mu.Lock()
	defer bt.mu.Unlock()

	now := time.Now()
	bt.samples = append(bt.samples, bandwidthSample{
		timestamp: now,
		bytesIn:   bytesIn,
		bytesOut:  bytesOut,
	})
	bt.totalIn += bytesIn
	bt.totalOut += bytesOut

	// Reset daily counters at midnight.
	today := startOfDay(now)
	if today.After(bt.dayStart) {
		bt.dailyIn = 0
		bt.dailyOut = 0
		bt.dayStart = today
	}
	bt.dailyIn += bytesIn
	bt.dailyOut += bytesOut
}

// collectSamples gathers bandwidth data from the libp2p host.
// In the actual implementation, this would read from the host's bandwidth counter.
func (bt *BandwidthTracker) collectSamples() {
	// Placeholder: in production, read from rcmgr or bandwidth counter metrics.
	// bt.addSample(host.GetBandwidthIn(), host.GetBandwidthOut())

	// Prune old samples.
	bt.mu.Lock()
	defer bt.mu.Unlock()
	cutoff := time.Now().Add(-bt.maxAge)
	i := 0
	for i < len(bt.samples) && bt.samples[i].timestamp.Before(cutoff) {
		i++
	}
	if i > 0 {
		bt.samples = bt.samples[i:]
	}
}

// getDailyCache returns daily bandwidth totals.
func (bt *BandwidthTracker) getDailyCache() (int64, int64) {
	bt.mu.RLock()
	defer bt.mu.RUnlock()
	return bt.dailyIn, bt.dailyOut
}

// GetStats returns bandwidth statistics as a BandwidthStats struct.
func (bt *BandwidthTracker) GetStats() *BandwidthStats {
	bt.mu.RLock()
	defer bt.mu.RUnlock()

	stats := &BandwidthStats{
		SessionIn:   bt.totalIn,
		SessionOut:  bt.totalOut,
		SessionTotal: bt.totalIn + bt.totalOut,
		DailyIn:     bt.dailyIn,
		DailyOut:    bt.dailyOut,
		DailyTotal:  bt.dailyIn + bt.dailyOut,
	}

	// Compute recent rates from last 60 seconds of samples.
	now := time.Now()
	cutoff := now.Add(-60 * time.Second)
	var recentIn, recentOut int64
	var count int
	for i := len(bt.samples) - 1; i >= 0 && bt.samples[i].timestamp.After(cutoff); i-- {
		recentIn += bt.samples[i].bytesIn
		recentOut += bt.samples[i].bytesOut
		count++
	}

	if count > 0 {
		stats.CurrentRateIn = float64(recentIn) / 60.0
		stats.CurrentRateOut = float64(recentOut) / 60.0
	}

	// sample count not in struct; skip
	return stats
}

// GetStatsJSON returns bandwidth statistics as JSON.
func (bt *BandwidthTracker) GetStatsJSON() string {
	stats := bt.GetStats()
	data, _ := json.Marshal(stats)
	return string(data)
}

// RestoreDailyCache restores daily bandwidth from a JSON cache.
func (bt *BandwidthTracker) RestoreDailyCache(jsonCache string) {
	var cache struct {
		DailyIn  int64  `json:"dailyIn"`
		DailyOut int64  `json:"dailyOut"`
		Date     string `json:"date"`
	}
	if err := json.Unmarshal([]byte(jsonCache), &cache); err != nil {
		LogWarn(ComponentBandwidth, "restore daily cache failed: "+err.Error())
		return
	}

	bt.mu.Lock()
	defer bt.mu.Unlock()

	// Only restore if same day.
	today := startOfDay(time.Now()).Format("2006-01-02")
	if cache.Date == today {
		bt.dailyIn = cache.DailyIn
		bt.dailyOut = cache.DailyOut
		LogInfo(ComponentBandwidth, "daily bandwidth cache restored")
	}
}
