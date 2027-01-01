package golib

import (
	"strings"

	"github.com/libp2p/go-libp2p/core/peer"
	ma "github.com/multiformats/go-multiaddr"
)

// ---------------------------------------------------------------------------
// Utility helpers used across the package.
// ---------------------------------------------------------------------------

// splitString splits s by sep, trimming each part.
func splitString(s, sep string) []string {
	if s == "" {
		return nil
	}
	parts := strings.Split(s, sep)
	result := make([]string, 0, len(parts))
	for _, p := range parts {
		p = strings.TrimSpace(p)
		if p != "" {
			result = append(result, p)
		}
	}
	return result
}

// containsString returns true if the slice contains the string.
func containsString(slice []string, s string) bool {
	for _, v := range slice {
		if v == s {
			return true
		}
	}
	return false
}

// findSubstring returns the index of substr in s, or -1.
func findSubstring(s, substr string) int {
	return strings.Index(s, substr)
}

// indexString returns the index of s in the slice, or -1.
func indexString(slice []string, s string) int {
	for i, v := range slice {
		if v == s {
			return i
		}
	}
	return -1
}

// multiaddrsToStrings converts a slice of multiaddrs to strings.
func multiaddrsToStrings(addrs []ma.Multiaddr) []string {
	result := make([]string, len(addrs))
	for i, a := range addrs {
		result[i] = a.String()
	}
	return result
}

// formatAddresses formats a slice of multiaddrs as a comma-separated string.
func formatAddresses(addrs []ma.Multiaddr) string {
	strs := multiaddrsToStrings(addrs)
	return strings.Join(strs, ", ")
}

// formatPeerAddresses formats peer address info as a comma-separated string.
func formatPeerAddresses(addrs []ma.Multiaddr) string {
	return formatAddresses(addrs)
}

// connAddrStrings extracts address strings from peer.AddrInfo.
func connAddrStrings(info peer.AddrInfo) []string {
	return multiaddrsToStrings(info.Addrs)
}

// extractIPFromAddr extracts the IP from a multiaddr string.
func extractIPFromAddr(addr string) string {
	parts := strings.Split(addr, "/")
	for i, p := range parts {
		if (p == "ip4" || p == "ip6") && i+1 < len(parts) {
			return parts[i+1]
		}
	}
	return ""
}

// extractPortFromAddr extracts the port from a multiaddr string.
func extractPortFromAddr(addr string) string {
	parts := strings.Split(addr, "/")
	for i, p := range parts {
		if (p == "tcp" || p == "udp") && i+1 < len(parts) {
			return parts[i+1]
		}
	}
	return ""
}

// extractTransportFromAddr returns the transport protocol name.
func extractTransportFromAddr(addr string) string {
	if strings.Contains(addr, "/quic") {
		return "quic"
	}
	if strings.Contains(addr, "/tcp") {
		return "tcp"
	}
	if strings.Contains(addr, "/udp") {
		return "udp"
	}
	return "unknown"
}

// ipVersionOfAddr returns "ipv4" or "ipv6".
func ipVersionOfAddr(addr string) string {
	if strings.Contains(addr, "/ip6/") {
		return "ipv6"
	}
	return "ipv4"
}

// isPublicAddress returns true if the IP is a public (non-private, non-loopback) address.
func isPublicAddress(addr string) bool {
	ip := extractIPFromAddr(addr)
	if ip == "" {
		return false
	}
	// Simple check for common private ranges.
	if strings.HasPrefix(ip, "10.") ||
		strings.HasPrefix(ip, "172.16.") || strings.HasPrefix(ip, "172.17.") ||
		strings.HasPrefix(ip, "172.18.") || strings.HasPrefix(ip, "172.19.") ||
		strings.HasPrefix(ip, "172.2") || strings.HasPrefix(ip, "172.3") ||
		strings.HasPrefix(ip, "192.168.") ||
		strings.HasPrefix(ip, "127.") ||
		ip == "0.0.0.0" || ip == "::1" || ip == "::" {
		return false
	}
	return true
}

// transportKey is used to group addresses by transport type.
type transportKey struct {
	transport string
	port      string
}

// countConnected returns the number of connected peers.
func countConnected(peers []peer.ID, isConnected func(peer.ID) bool) int {
	n := 0
	for _, p := range peers {
		if isConnected(p) {
			n++
		}
	}
	return n
}
