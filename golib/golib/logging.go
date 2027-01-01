package golib

import (
	"encoding/json"
	"fmt"
	"strings"
	"sync"
	"time"
)

// ---------------------------------------------------------------------------
// Logger — ring-buffer logger with component/level filtering.
// ---------------------------------------------------------------------------

// Logger is a thread-safe ring-buffer logger. A global instance is created
// once via InitLogger or InitLogging.
type Logger struct {
	mu      sync.Mutex
	entries []LogEntry
	maxSize int
	level   string
}

var (
	globalLogger *Logger
	loggerOnce   sync.Once
)

// InitLogger initialises the global logger at the given level.
func InitLogger(level string) error {
	var initErr error
	loggerOnce.Do(func() {
		globalLogger = &Logger{
			maxSize: 5000,
			level:   level,
		}
	})
	return initErr
}

// InitLogging is an alias for InitLogger (kept for backward compatibility).
func InitLogging(level string) error {
	return InitLogger(level)
}

// ensureLogger lazily creates a default logger if none exists.
func ensureLogger() *Logger {
	if globalLogger == nil {
		_ = InitLogger(LogLevelInfo)
	}
	return globalLogger
}

// Log adds a log entry.
func Log(level, component, event, message string) {
	l := ensureLogger()
	l.mu.Lock()
	defer l.mu.Unlock()

	entry := LogEntry{
		Timestamp: time.Now().UnixMilli(),
		Level:     level,
		Component: component,
		Event:     event,
		Message:   message,
	}
	l.entries = append(l.entries, entry)
	if len(l.entries) > l.maxSize {
		l.entries = l.entries[len(l.entries)-l.maxSize:]
	}
}

// Convenience log functions.
func LogDebug(component, msg string) { Log(LogLevelDebug, component, "", msg) }
func LogInfo(component, msg string)  { Log(LogLevelInfo, component, "", msg) }
func LogWarn(component, msg string)  { Log(LogLevelWarn, component, "", msg) }
func LogError(component, msg string) { Log(LogLevelError, component, "", msg) }

// GetLogCount returns the number of buffered log entries.
func GetLogCount() int64 {
	l := ensureLogger()
	l.mu.Lock()
	defer l.mu.Unlock()
	return int64(len(l.entries))
}

// GetLogs returns all buffered entries as JSON.
func GetLogs() string {
	l := ensureLogger()
	l.mu.Lock()
	defer l.mu.Unlock()
	b, _ := json.Marshal(l.entries)
	return string(b)
}

// GetLogsFiltered returns log entries whose component or message
// contains the filter substring.
func GetLogsFiltered(filter string) string {
	l := ensureLogger()
	l.mu.Lock()
	defer l.mu.Unlock()

	var filtered []LogEntry
	lf := strings.ToLower(filter)
	for _, e := range l.entries {
		if strings.Contains(strings.ToLower(e.Component), lf) ||
			strings.Contains(strings.ToLower(e.Message), lf) {
			filtered = append(filtered, e)
		}
	}
	b, _ := json.Marshal(filtered)
	return string(b)
}

// ClearLogs empties the log buffer.
func ClearLogs() {
	l := ensureLogger()
	l.mu.Lock()
	defer l.mu.Unlock()
	l.entries = l.entries[:0]
}

// ---------------------------------------------------------------------------
// Debug logs — separate ring buffer for verbose debug logging.
// ---------------------------------------------------------------------------

var (
	debugMu   sync.Mutex
	debugLogs []LogEntry
)

// GetDebugLogCount returns the number of debug log entries.
func GetDebugLogCount() int64 {
	debugMu.Lock()
	defer debugMu.Unlock()
	return int64(len(debugLogs))
}

// GetDebugLogs returns all debug entries as JSON.
func GetDebugLogs() string {
	debugMu.Lock()
	defer debugMu.Unlock()
	b, _ := json.Marshal(debugLogs)
	return string(b)
}

// GetDebugLogsFiltered returns filtered debug entries.
func GetDebugLogsFiltered(filter string) string {
	debugMu.Lock()
	defer debugMu.Unlock()

	var filtered []LogEntry
	lf := strings.ToLower(filter)
	for _, e := range debugLogs {
		if strings.Contains(strings.ToLower(e.Component), lf) ||
			strings.Contains(strings.ToLower(e.Message), lf) {
			filtered = append(filtered, e)
		}
	}
	b, _ := json.Marshal(filtered)
	return string(b)
}

// ClearDebugLogs empties the debug log buffer.
func ClearDebugLogs() {
	debugMu.Lock()
	defer debugMu.Unlock()
	debugLogs = debugLogs[:0]
}

// logDebugEntry adds an entry to the debug ring buffer (max 10 000 entries).
func logDebugEntry(component, event, msg string) {
	debugMu.Lock()
	defer debugMu.Unlock()

	debugLogs = append(debugLogs, LogEntry{
		Timestamp: time.Now().UnixMilli(),
		Level:     LogLevelDebug,
		Component: component,
		Event:     event,
		Message:   msg,
	})
	if len(debugLogs) > 10000 {
		debugLogs = debugLogs[len(debugLogs)-10000:]
	}
}

// ---------------------------------------------------------------------------
// Formatting helpers (used by golib.go)
// ---------------------------------------------------------------------------

func formatFloat(f float64) string { return fmt.Sprintf("%.1f", f) }
func formatInt(n int64) string     { return fmt.Sprintf("%d", n) }
