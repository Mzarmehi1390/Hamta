package golib

import (
	"context"
	"fmt"

	dht "github.com/libp2p/go-libp2p-kad-dht"
	pubsub "github.com/libp2p/go-libp2p-pubsub"
	"github.com/libp2p/go-libp2p"
	"github.com/libp2p/go-libp2p/core/crypto"
	"github.com/libp2p/go-libp2p/core/host"
	"github.com/libp2p/go-libp2p/core/peer"
	"github.com/libp2p/go-libp2p/core/protocol"
	"github.com/libp2p/go-libp2p/p2p/security/noise"
	libp2ptls "github.com/libp2p/go-libp2p/p2p/security/tls"
	libp2pquic "github.com/libp2p/go-libp2p/p2p/transport/quic"
	"github.com/libp2p/go-libp2p/p2p/transport/tcp"
	"github.com/libp2p/go-libp2p/p2p/transport/websocket"

	ma "github.com/multiformats/go-multiaddr"
)

// ---------------------------------------------------------------------------
// createLibp2pHost — constructs and configures the libp2p host.
// ---------------------------------------------------------------------------

func createLibp2pHost(ctx context.Context, privKey crypto.PrivKey, port int64, cfg *P2PConfig, relayPeerSource func(context.Context, int) <-chan peer.AddrInfo) (host.Host, error) {
	listenPort := fmt.Sprintf("%d", port)

	// Build listen addresses.
	listenAddrs := []string{
		"/ip4/0.0.0.0/tcp/" + listenPort,
		"/ip6/::/tcp/" + listenPort,
		"/ip4/0.0.0.0/udp/" + listenPort + "/quic-v1",
		"/ip6/::/udp/" + listenPort + "/quic-v1",
	}

	var maddrs []ma.Multiaddr
	for _, s := range listenAddrs {
		maddr, err := ma.NewMultiaddr(s)
		if err != nil {
			continue
		}
		maddrs = append(maddrs, maddr)
	}

	opts := []libp2p.Option{
		libp2p.Identity(privKey),
		libp2p.ListenAddrs(maddrs...),

		// Transports.
		libp2p.Transport(tcp.NewTCPTransport),
		libp2p.Transport(libp2pquic.NewTransport),
		libp2p.Transport(websocket.New),

		// Security.
		libp2p.Security(noise.ID, noise.New),
		libp2p.Security(libp2ptls.ID, libp2ptls.New),

		// NAT
		libp2p.NATPortMap(),
		libp2p.EnableHolePunching(),
		libp2p.EnableAutoRelayWithPeerSource(func(ctx context.Context, numPeers int) <-chan peer.AddrInfo {
			ch := make(chan peer.AddrInfo)
			close(ch)
			return ch
		}),
	}

	// Enable Circuit Relay v2 client if configured.
	if cfg.EnableRelay {
		opts = append(opts, libp2p.EnableRelay())
		if relayPeerSource != nil {
			// Dynamic relay discovery: candidates are fed at runtime.
			opts = append(opts, libp2p.EnableAutoRelayWithPeerSource(relayPeerSource))
			LogInfo(ComponentRelay, "Circuit Relay v2 enabled with dynamic discovery")
		} else {
			// Parse configured relay multiaddrs into peer.AddrInfo.
			var relayInfos []peer.AddrInfo
			for _, r := range cfg.RelayNodes {
				maddr, err := ma.NewMultiaddr(r)
				if err != nil {
					LogWarn(ComponentRelay, "invalid relay multiaddr: "+r+" ("+err.Error()+")")
					continue
				}
				ai, err := peer.AddrInfoFromP2pAddr(maddr)
				if err != nil {
					LogWarn(ComponentRelay, "relay addr info failed: "+r+" ("+err.Error()+")")
					continue
				}
				relayInfos = append(relayInfos, *ai)
			}
			if len(relayInfos) > 0 {
				opts = append(opts, libp2p.EnableAutoRelayWithStaticRelays(relayInfos))
				LogInfo(ComponentRelay, fmt.Sprintf("Circuit Relay v2 enabled with %d relay(s)", len(relayInfos)))
			}
		}
	}

	h, err := libp2p.New(opts...)
	if err != nil {
		return nil, fmt.Errorf("libp2p host creation failed: %w", err)
	}

	LogInfo(ComponentNode, fmt.Sprintf("host created on port %s, ID: %s", listenPort, h.ID()))
	return h, nil
}

// ---------------------------------------------------------------------------
// createAminoDHT — creates the public Amino DHT instance.
// ---------------------------------------------------------------------------

func createAminoDHT(ctx context.Context, h host.Host, cfg *P2PConfig) (*dht.IpfsDHT, error) {
	bootstrapPeers := getBootstrapPeers()

	opts := []dht.Option{
		dht.Mode(dht.ModeAutoServer),
		dht.BootstrapPeers(bootstrapPeers...),
		dht.ProtocolPrefix(protocol.ID("/ipfs")),
	}

	d, err := dht.New(ctx, h, opts...)
	if err != nil {
		return nil, fmt.Errorf("amino DHT creation failed: %w", err)
	}

	if err := d.Bootstrap(ctx); err != nil {
		LogWarn(ComponentDHT, "amino DHT bootstrap failed: "+err.Error())
	}

	LogInfo(ComponentDHT, "amino DHT initialized")
	return d, nil
}

// ---------------------------------------------------------------------------
// createAppDHT — creates the private application-scoped DHT.
// ---------------------------------------------------------------------------

func createAppDHT(ctx context.Context, h host.Host, cfg *P2PConfig) (*dht.IpfsDHT, error) {
	opts := []dht.Option{
		dht.Mode(dht.ModeAutoServer),
		dht.ProtocolPrefix(protocol.ID(DefaultAppProtocolPrefix + "kad/1.0.0")),
	}

	d, err := dht.New(ctx, h, opts...)
	if err != nil {
		return nil, fmt.Errorf("app DHT creation failed: %w", err)
	}

	if err := d.Bootstrap(ctx); err != nil {
		LogWarn(ComponentDHT, "app DHT bootstrap failed: "+err.Error())
	}

	LogInfo(ComponentDHT, "app DHT initialized (protocol: "+DefaultAppProtocolPrefix+"kad/1.0.0)")
	return d, nil
}

// ---------------------------------------------------------------------------
// createPubSub — creates the GossipSub PubSub instance.
// ---------------------------------------------------------------------------

func createPubSub(ctx context.Context, h host.Host, cfg *P2PConfig) (*pubsub.PubSub, error) {
	opts := []pubsub.Option{
		pubsub.WithMessageSigning(true),
		pubsub.WithStrictSignatureVerification(true),
	}

	// Configure flood publish for small networks.
	opts = append(opts, pubsub.WithFloodPublish(true))

	ps, err := pubsub.NewGossipSub(ctx, h, opts...)
	if err != nil {
		return nil, fmt.Errorf("GossipSub creation failed: %w", err)
	}

	LogInfo(ComponentPubSub, "GossipSub initialized")
	return ps, nil
}

// ---------------------------------------------------------------------------
// Helpers
// ---------------------------------------------------------------------------

// peerInfosToAddrs converts AddrInfos to multiaddrs suitable for DHT bootstrap.
func peerInfosToAddrs(ais []peer.AddrInfo) []ma.Multiaddr {
	var addrs []ma.Multiaddr
	for _, ai := range ais {
		for _, addr := range ai.Addrs {
			full, err := ma.NewMultiaddr(addr.String() + "/p2p/" + ai.ID.String())
			if err == nil {
				addrs = append(addrs, full)
			}
		}
	}
	return addrs
}
