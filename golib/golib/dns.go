package golib

import (
	"context"
	"net"
	"strings"
	"sync"

	madns "github.com/multiformats/go-multiaddr-dns"
	ma "github.com/multiformats/go-multiaddr"
	"github.com/miekg/dns"
)

// ---------------------------------------------------------------------------
// Android DNS configuration.
//
// Android does not expose /etc/resolv.conf, so the app must provide DNS
// server addresses at runtime via ConfigureAndroidDNS.
// ---------------------------------------------------------------------------

var (
	androidDNSServers     []string
	androidDNSServersLock sync.RWMutex
)

// ConfigureAndroidDNS sets the DNS servers from a comma-separated list.
// Called from Kotlin before node creation.
func ConfigureAndroidDNS(servers string) {
	SetAndroidDNSServers(servers)
}

// SetAndroidDNSServers stores the DNS servers for use by the custom resolver.
func SetAndroidDNSServers(servers string) {
	androidDNSServersLock.Lock()
	defer androidDNSServersLock.Unlock()

	parts := splitString(servers, ",")
	androidDNSServers = make([]string, 0, len(parts))
	for _, s := range parts {
		s = strings.TrimSpace(s)
		if s != "" {
			// Ensure port suffix.
			if !strings.Contains(s, ":") {
				s += ":53"
			}
			androidDNSServers = append(androidDNSServers, s)
		}
	}
	logDebugEntry(ComponentNode, "dns_not_configured", "android DNS servers set: "+servers)
}

// getDNSServers returns the configured DNS servers.
func getDNSServers() []string {
	androidDNSServersLock.RLock()
	defer androidDNSServersLock.RUnlock()
	return append([]string{}, androidDNSServers...)
}

// hasSystemDNSConfig returns true if the system has resolv.conf or equivalent.
func hasSystemDNSConfig() bool {
	cfg, err := dns.ClientConfigFromFile("/etc/resolv.conf")
	return err == nil && len(cfg.Servers) > 0
}

// customDNSResolver creates a net.Resolver that uses the configured android DNS servers.
func customDNSResolver() *net.Resolver {
	return &net.Resolver{
		PreferGo: true,
		Dial: func(ctx context.Context, network, address string) (net.Conn, error) {
			servers := getDNSServers()
			if len(servers) == 0 {
				// Fallback to system default.
				var d net.Dialer
				return d.DialContext(ctx, network, address)
			}
			// Try each configured server.
			var d net.Dialer
			for _, srv := range servers {
				conn, err := d.DialContext(ctx, "udp", srv)
				if err == nil {
					return conn, nil
				}
			}
			// Last resort: try the originally requested address.
			return d.DialContext(ctx, network, address)
		},
	}
}

// getMadnsResolver returns a multiaddr-dns resolver configured for Android.
func getMadnsResolver() *madns.Resolver {
	resolver, err := madns.NewResolver(madns.WithDefaultResolver(customDNSResolver()))
	if err != nil {
		LogWarn(ComponentNode, "failed to create madns resolver, using default: "+err.Error())
		return madns.DefaultResolver
	}
	return resolver
}

// resolveDNSAddr attempts to resolve a /dnsaddr multiaddr.
func resolveDNSAddr(ctx context.Context, addr ma.Multiaddr) ([]ma.Multiaddr, error) {
	return resolveDNSAddrRecursive(ctx, addr, 0)
}

// resolveDNSAddrRecursive resolves /dnsaddr multiaddrs with recursion depth limit.
func resolveDNSAddrRecursive(ctx context.Context, addr ma.Multiaddr, depth int) ([]ma.Multiaddr, error) {
	if depth > 5 {
		return []ma.Multiaddr{addr}, nil
	}

	resolver := getMadnsResolver()
	resolved, err := resolver.Resolve(ctx, addr)
	if err != nil {
		return nil, err
	}

	var result []ma.Multiaddr
	for _, r := range resolved {
		// Check if still a dnsaddr — recurse if so.
		if isDNSAddr(r) {
			sub, err := resolveDNSAddrRecursive(ctx, r, depth+1)
			if err == nil {
				result = append(result, sub...)
			}
		} else {
			result = append(result, r)
		}
	}
	return result, nil
}

// isDNSAddr returns true if the multiaddr contains a dnsaddr component.
func isDNSAddr(addr ma.Multiaddr) bool {
	return strings.Contains(addr.String(), "/dnsaddr/")
}
