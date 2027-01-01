package golib

import (
	"github.com/libp2p/go-libp2p/core/peer"
	ma "github.com/multiformats/go-multiaddr"
)

// ---------------------------------------------------------------------------
// Bootstrap peers — three tiers of fallback.
// ---------------------------------------------------------------------------

// defaultBootstrapPeersDNSPrimary are DNS-resolved IPFS/libp2p bootstrap nodes.
var defaultBootstrapPeersDNSPrimary = []string{
	"/dnsaddr/bootstrap.libp2p.io/p2p/QmNnooDu7bfjPFoTZYxMNLWUQJyrVwtbZg5gBMjTezGAJN",
	"/dnsaddr/bootstrap.libp2p.io/p2p/QmQCU2EcMqAqQPR2i9bChDtGNJchTbq5TbXJJ16u19uLTa",
	"/dnsaddr/bootstrap.libp2p.io/p2p/QmbLHAnMoJPWSCR5Zhtx6BHJX9KiKNN6tpvbUcqanj75Nb",
	"/dnsaddr/bootstrap.libp2p.io/p2p/QmcZf59bWwK5XFi76CZX8cbJ4BhTzzA3gU1ZjYZcYW3dwt",
}

// defaultBootstrapPeersDNSFallback are additional DNS bootstrap entries.
var defaultBootstrapPeersDNSFallback = []string{
	"/dnsaddr/am6.bootstrap.libp2p.io/p2p/QmbLHAnMoJPWSCR5Zhtx6BHJX9KiKNN6tpvbUcqanj75Nb",
	"/dnsaddr/ny5.bootstrap.libp2p.io/p2p/QmQCU2EcMqAqQPR2i9bChDtGNJchTbq5TbXJJ16u19uLTa",
	"/dnsaddr/sg1.bootstrap.libp2p.io/p2p/QmcZf59bWwK5XFi76CZX8cbJ4BhTzzA3gU1ZjYZcYW3dwt",
	"/dnsaddr/sv15.bootstrap.libp2p.io/p2p/QmNnooDu7bfjPFoTZYxMNLWUQJyrVwtbZg5gBMjTezGAJN",
}

// defaultBootstrapPeersIPFallback are hardcoded IP addresses as last resort.
var defaultBootstrapPeersIPFallback = []string{
	"/ip4/104.131.131.82/tcp/4001/p2p/QmaCpDMGvV2BGHeYERUEnRQAwe3N8SzbUtfsmvsqQLuvuJ",
	"/ip4/104.131.131.82/udp/4001/quic-v1/p2p/QmaCpDMGvV2BGHeYERUEnRQAwe3N8SzbUtfsmvsqQLuvuJ",
	"/ip4/139.178.65.157/tcp/4001/p2p/QmUGhP2X8xo9dsj45vqx1H6i5WqPqLqmLQsHTTxd1kBqR3",
	"/ip4/139.178.65.157/udp/4001/quic-v1/p2p/QmUGhP2X8xo9dsj45vqx1H6i5WqPqLqmLQsHTTxd1kBqR3",
	"/ip4/139.178.91.71/tcp/4001/p2p/QmNnooDu7bfjPFoTZYxMNLWUQJyrVwtbZg5gBMjTezGAJN",
	"/ip4/139.178.91.71/udp/4001/quic-v1/p2p/QmNnooDu7bfjPFoTZYxMNLWUQJyrVwtbZg5gBMjTezGAJN",
	"/ip4/145.40.118.135/tcp/4001/p2p/QmQCU2EcMqAqQPR2i9bChDtGNJchTbq5TbXJJ16u19uLTa",
	"/ip4/145.40.118.135/udp/4001/quic-v1/p2p/QmQCU2EcMqAqQPR2i9bChDtGNJchTbq5TbXJJ16u19uLTa",
	"/ip4/147.75.87.27/tcp/4001/p2p/QmbLHAnMoJPWSCR5Zhtx6BHJX9KiKNN6tpvbUcqanj75Nb",
	"/ip4/147.75.87.27/udp/4001/quic-v1/p2p/QmbLHAnMoJPWSCR5Zhtx6BHJX9KiKNN6tpvbUcqanj75Nb",
}

// getBootstrapPeers resolves bootstrap multiaddrs using all three tiers.
// It tries DNS primary first, then DNS fallback, then IP fallback.
func getBootstrapPeers() []peer.AddrInfo {
	var result []peer.AddrInfo
	seen := make(map[peer.ID]bool)

	addFromStrings := func(addrs []string) {
		for _, s := range addrs {
			maddr, err := ma.NewMultiaddr(s)
			if err != nil {
				LogWarn(ComponentBootstrap, "bad bootstrap addr: "+err.Error())
				continue
			}
			ai, err := peer.AddrInfoFromP2pAddr(maddr)
			if err != nil {
				LogWarn(ComponentBootstrap, "bad bootstrap peer: "+err.Error())
				continue
			}
			if !seen[ai.ID] {
				seen[ai.ID] = true
				result = append(result, *ai)
			}
		}
	}

	// Tier 1: DNS primary
	addFromStrings(defaultBootstrapPeersDNSPrimary)
	if len(result) > 0 {
		LogInfo(ComponentBootstrap, "bootstrap_resolved via DNS primary")
		return result
	}

	// Tier 2: DNS fallback
	LogInfo(ComponentBootstrap, "TIER2_DNS_FALLBACK")
	addFromStrings(defaultBootstrapPeersDNSFallback)
	if len(result) > 0 {
		LogInfo(ComponentBootstrap, "bootstrap_resolved via DNS fallback")
		return result
	}

	// Tier 3: hardcoded IPs
	addFromStrings(defaultBootstrapPeersIPFallback)
	LogInfo(ComponentBootstrap, "bootstrap_resolved via IP fallback")
	return result
}

// getBootstrapPeerIDs returns just the peer IDs from bootstrap addresses.
func getBootstrapPeerIDs() []peer.ID {
	peers := getBootstrapPeers()
	ids := make([]peer.ID, len(peers))
	for i, p := range peers {
		ids[i] = p.ID
	}
	return ids
}
