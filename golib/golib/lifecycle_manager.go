package golib

import (
	"fmt"
	"sync"
	"time"
)

// ---------------------------------------------------------------------------
// LifecycleManager — manages the node's state machine.
// ---------------------------------------------------------------------------

// lifecycleState represents the node's operational state.
type lifecycleState int

const (
	stateBootstrap       lifecycleState = iota // Initial bootstrap connections
	stateActiveDiscovery                       // Actively finding topic peers
	stateSteadyState                           // Healthy, maintenance mode
	stateDormant                               // Minimal activity (background)
)

func (s lifecycleState) String() string {
	switch s {
	case stateBootstrap:
		return "bootstrap"
	case stateActiveDiscovery:
		return "active_discovery"
	case stateSteadyState:
		return "steady_state"
	case stateDormant:
		return "dormant"
	default:
		return "unknown"
	}
}

// LifecycleManager manages the node state machine:
// Bootstrap → ActiveDiscovery → SteadyState → Dormant
type LifecycleManager struct {
	mu    sync.RWMutex
	pn    *P2PNode
	state lifecycleState

	// Timing
	stateEntered time.Time
	ticker       *time.Ticker
	stopCh       chan struct{}

	// Thresholds
	bootstrapDuration   time.Duration
	steadyCheckInterval time.Duration
	dormantDelay        time.Duration

	// Counters
	stateTransitions int
}

// newLifecycleManager creates a new lifecycle manager.
func newLifecycleManager(pn *P2PNode) *LifecycleManager {
	cfg := pn.cfg
	return &LifecycleManager{
		pn:                  pn,
		state:               stateBootstrap,
		stateEntered:        time.Now(),
		bootstrapDuration:   secondsToDuration(cfg.BootstrapTimeout),
		steadyCheckInterval: 30 * time.Second,
		dormantDelay:        5 * time.Minute,
		stopCh:              make(chan struct{}),
	}
}

// start begins the lifecycle management loop.
func (lm *LifecycleManager) start() {
	lm.mu.Lock()
	lm.state = stateBootstrap
	lm.stateEntered = time.Now()
	lm.ticker = time.NewTicker(10 * time.Second)
	lm.mu.Unlock()

	LogInfo(ComponentLifecycle, "lifecycle manager started, state=bootstrap")
	go lm.loop()
}

// stop halts the lifecycle manager.
func (lm *LifecycleManager) stop() {
	lm.mu.Lock()
	defer lm.mu.Unlock()
	if lm.ticker != nil {
		lm.ticker.Stop()
	}
	close(lm.stopCh)
	LogInfo(ComponentLifecycle, "lifecycle manager stopped")
}

// loop is the main lifecycle evaluation loop.
func (lm *LifecycleManager) loop() {
	for {
		select {
		case <-lm.ticker.C:
			lm.evaluate()
		case <-lm.stopCh:
			return
		}
	}
}

// evaluate checks current state and transitions when appropriate.
func (lm *LifecycleManager) evaluate() {
	lm.mu.Lock()
	defer lm.mu.Unlock()

	elapsed := time.Since(lm.stateEntered)
	connCount := lm.pn.connectionCount()
	cfg := lm.pn.cfg

	switch lm.state {
	case stateBootstrap:
		// Transition to active discovery after bootstrap timeout or sufficient connections.
		if elapsed > lm.bootstrapDuration || connCount >= int(cfg.MinConnections) {
			lm.transitionTo(stateActiveDiscovery)
		}

	case stateActiveDiscovery:
		// Transition to steady state once we have enough topic connections.
		if connCount >= int(cfg.MinConnections) && elapsed > 30*time.Second {
			lm.transitionTo(stateSteadyState)
		}

	case stateSteadyState:
		// Drop to dormant if idle for long.
		if lm.pn.IsDeepIdle() && elapsed > lm.dormantDelay {
			lm.transitionTo(stateDormant)
		}
		// Revert to active discovery if connections drop.
		if connCount < int(cfg.MinConnections) {
			lm.transitionTo(stateActiveDiscovery)
		}

	case stateDormant:
		// Wake up if progress needed.
		if !lm.pn.IsDeepIdle() || connCount < int(cfg.MinConnections)/2 {
			lm.transitionTo(stateActiveDiscovery)
		}
	}
}

// transitionTo moves to a new lifecycle state.
func (lm *LifecycleManager) transitionTo(newState lifecycleState) {
	oldState := lm.state
	lm.state = newState
	lm.stateEntered = time.Now()
	lm.stateTransitions++

	LogInfo(ComponentLifecycle, fmt.Sprintf("state: %s → %s (transition #%d)",
		oldState, newState, lm.stateTransitions))

	// Adjust ticker interval based on new state.
	switch newState {
	case stateBootstrap:
		lm.ticker.Reset(5 * time.Second)
	case stateActiveDiscovery:
		lm.ticker.Reset(10 * time.Second)
		// Start focused discovery engine.
		if lm.pn.discovery != nil {
			lm.pn.discovery.start(lm.pn.ctx)
		}
	case stateSteadyState:
		lm.ticker.Reset(30 * time.Second)
		// Re-advertise all topics.
		if lm.pn.topics != nil {
			go lm.pn.topics.advertiseAllTopics()
		}
	case stateDormant:
		lm.ticker.Reset(60 * time.Second)
		// Stop focused discovery.
		if lm.pn.discovery != nil {
			lm.pn.discovery.stopEngine()
		}
	}
}

// getState returns the current lifecycle state.
func (lm *LifecycleManager) getState() lifecycleState {
	lm.mu.RLock()
	defer lm.mu.RUnlock()
	return lm.state
}

// getStateName returns the current state as a string.
func (lm *LifecycleManager) getStateName() string {
	return lm.getState().String()
}

// getStateAge returns how long we've been in the current state.
func (lm *LifecycleManager) getStateAge() time.Duration {
	lm.mu.RLock()
	defer lm.mu.RUnlock()
	return time.Since(lm.stateEntered)
}

// isDormant returns whether the node is dormant.
func (lm *LifecycleManager) isDormant() bool {
	return lm.getState() == stateDormant
}

// isBootstrapping returns whether the node is still bootstrapping.
func (lm *LifecycleManager) isBootstrapping() bool {
	return lm.getState() == stateBootstrap
}

// statusString returns human-readable lifecycle status.
func (lm *LifecycleManager) statusString() string {
	lm.mu.RLock()
	defer lm.mu.RUnlock()
	return fmt.Sprintf("state=%s age=%s transitions=%d",
		lm.state, time.Since(lm.stateEntered).Round(time.Second), lm.stateTransitions)
}
