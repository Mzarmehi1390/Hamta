package golib

import (
	"context"
	"fmt"
	"testing"
	"time"

	relayv2 "github.com/libp2p/go-libp2p/p2p/protocol/circuitv2/relay"
	relayclient "github.com/libp2p/go-libp2p/p2p/protocol/circuitv2/client"

	"github.com/libp2p/go-libp2p"
	"github.com/libp2p/go-libp2p/core/host"
	"github.com/libp2p/go-libp2p/core/network"
	"github.com/libp2p/go-libp2p/core/peer"
	"github.com/libp2p/go-libp2p/core/peerstore"
	ma "github.com/multiformats/go-multiaddr"
)

func TestCircuitRelayV2_Integration(t *testing.T) {
	if testing.Short() {
		t.Skip("integration test")
	}
	ctx, cancel := context.WithTimeout(context.Background(), 90*time.Second)
	defer cancel()

	// Relay server host.
	relayHost, err := libp2p.New(libp2p.ListenAddrStrings("/ip4/127.0.0.1/tcp/0"))
	if err != nil {
		t.Fatal(err)
	}
	defer relayHost.Close()
	if _, err := relayv2.New(relayHost); err != nil {
		t.Fatal(err)
	}

	// Peer A (destination) - only reachable via relay.
	peerA, err := libp2p.New(
		libp2p.ListenAddrStrings("/ip4/127.0.0.1/tcp/0"),
		libp2p.EnableRelay(),
	)
	if err != nil {
		t.Fatal(err)
	}
	defer peerA.Close()

	// Peer B (source).
	peerB, err := libp2p.New(
		libp2p.ListenAddrStrings("/ip4/127.0.0.1/tcp/0"),
		libp2p.EnableRelay(),
	)
	if err != nil {
		t.Fatal(err)
	}
	defer peerB.Close()

	for _, p := range []host.Host{peerA, peerB} {
		if err := p.Connect(ctx, peer.AddrInfo{ID: relayHost.ID(), Addrs: relayHost.Addrs()}); err != nil {
			t.Fatalf("connect to relay: %v", err)
		}
	}

	// Register a stream handler on peer A to echo.
	peerA.SetStreamHandler("/test/1.0.0", func(s network.Stream) {
		defer s.Close()
		buf := make([]byte, 64)
		n, _ := s.Read(buf)
		s.Write(buf[:n])
	})

	// Reserve on relay for peer A.
	r, err := relayclient.Reserve(ctx, peerA, peer.AddrInfo{ID: relayHost.ID(), Addrs: relayHost.Addrs()})
	if err != nil {
		t.Fatalf("reserve (peerA): %v", err)
	}
	t.Logf("peerA reservation expires %s", r.Expiration)

	// peerB dials peerA via relay circuit.
	relayMA, err := ma.NewMultiaddr(fmt.Sprintf("/p2p/%s/p2p-circuit/p2p/%s",
		relayHost.ID(), peerA.ID()))
	if err != nil {
		t.Fatal(err)
	}
	peerB.Peerstore().AddAddr(peerA.ID(), relayMA, peerstore.TempAddrTTL)
	if err := peerB.Connect(ctx, peer.AddrInfo{ID: peerA.ID(), Addrs: []ma.Multiaddr{relayMA}}); err != nil {
		t.Fatalf("relayed connect: %v", err)
	}
	t.Logf("connectedness=%v", peerB.Network().Connectedness(peerA.ID()))

	// Round-trip message.
	s, err := peerB.NewStream(network.WithAllowLimitedConn(ctx, "test"), peerA.ID(), "/test/1.0.0")
	if err != nil {
		t.Fatalf("new stream: %v", err)
	}
	defer s.Close()
	msg := []byte("hello-relay")
	if _, err := s.Write(msg); err != nil {
		t.Fatal(err)
	}
	s.CloseWrite()
	buf := make([]byte, 64)
	n, err := s.Read(buf)
	if err != nil && err.Error() != "EOF" {
		t.Fatalf("read: %v", err)
	}
	if string(buf[:n]) != "hello-relay" {
		t.Fatalf("mismatch: got %q", string(buf[:n]))
	}
	t.Logf("relayed round-trip ok (%d bytes)", n)
}
