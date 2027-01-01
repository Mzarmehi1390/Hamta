# golib — Reconstructed Source Code

> **Disclaimer**: This source code was **reverse-engineered** from the compiled
> `golib.aar` binary. It is a best-effort reconstruction based on:
> - Decompiled Java class signatures (56 classes via `javap`)
> - Extracted Go symbols from `libgojni.so` (44.5 MB arm64 ELF)
> - Identified Go module dependencies (99 packages)
> - Protocol strings, bootstrap peers, and constants found in the binary
> - App integration analysis (`P2PLibraryRepository.kt`)

## Module

```
github.com/example/p2pchat/golib
```

Go compiler: **go1.25.6** (from binary metadata)

## Architecture

```
┌──────────────────────────────────────────────────┐
│                    P2PNode                        │  ← gomobile-exported wrapper
│  (51 methods, mobile-friendly types)              │
├──────────────────────────────────────────────────┤
│                     Node                          │  ← lower-level libp2p host
│  (46 methods, direct messaging, peer mgmt)        │
├───────────┬───────────┬──────────┬───────────────┤
│  Topic    │  Conn     │ Focused  │  Lifecycle    │
│  Manager  │  Priority │ Discovery│  Manager      │
│  (48 sym) │  Mgr (13) │ Engine   │  (42 methods) │
├───────────┼───────────┼──────────┼───────────────┤
│  Bandwidth│  Stream   │  Self    │  Peer         │
│  Tracker  │  Handler  │  AddrBook│  AddrBook     │
└───────────┴───────────┴──────────┴───────────────┘
```

## Files

| File | Description |
|------|-------------|
| `golib/golib.go` | Package doc, version constants, component names, protocol prefix |
| `golib/types.go` | All data types (TopicMessage, BandwidthStats, PeerAnnouncement, etc.) |
| `golib/handlers.go` | 10 callback interfaces + adapters for gomobile |
| `golib/config.go` | P2PConfig (40 fields), DefaultConfig, serialization |
| `golib/profiles.go` | 4 config profiles (default, low_power, performance, privacy) |
| `golib/crypto.go` | Ed25519 key generation, base64 encoding, peer ID derivation |
| `golib/node.go` | Node struct — libp2p host wrapper, StreamHandler |
| `golib/p2pnode.go` | P2PNode — top-level mobile wrapper with all managers |
| `golib/topic_manager.go` | GossipSub topic management + DHT topic discovery |
| `golib/connection_priority.go` | Connection priority + eviction |
| `golib/focused_discovery.go` | Multi-phase priority discovery engine |
| `golib/lifecycle_manager.go` | State machine: Bootstrap→ActiveDiscovery→SteadyState→Dormant |
| `golib/bandwidth_tracker.go` | Bandwidth sampling and daily stats |
| `golib/host_builder.go` | libp2p host, Amino/App DHT, GossipSub construction |
| `golib/bootstrap.go` | 3-tier bootstrap peers (DNS primary/fallback, IP fallback) |
| `golib/dns.go` | Android DNS config, multiaddr-dns resolution |
| `golib/logging.go` | Ring-buffer logger, debug logs |
| `golib/stats.go` | Stats aggregator (connection counts, topic messages) |
| `golib/address_book.go` | Self address book + peer address book |
| `golib/utils.go` | String/multiaddr/IP utilities |

## Protocol Stack

| Layer | Technology |
|-------|-----------|
| Transport | TCP, QUIC-v1, WebSocket, WebRTC |
| Security | Noise, TLS |
| Multiplexing | yamux |
| PubSub | GossipSub |
| DHT | Kademlia (Amino public + App private) |
| Discovery | mDNS, DHT Provide/FindProviders |
| NAT | AutoRelay, Hole Punching, UPnP |

## Custom Protocols

- `/p2pchat/discovery/1.0.0` — direct peer messaging
- `/p2pchat/kad/1.0.0` — app-scoped Kademlia DHT
- `/p2pchat/topic/Peer` — topic peer announcements
- `/p2pchat/topic/<name>` — named message topics

## Building

```bash
# Prerequisites
go install golang.org/x/mobile/cmd/gomobile@latest
gomobile init

# Build AAR
make aar

# Run tests
make test
```

## Key Dependencies (23 primary)

- `github.com/libp2p/go-libp2p` — core P2P host
- `github.com/libp2p/go-libp2p-kad-dht` — Kademlia DHT
- `github.com/libp2p/go-libp2p-pubsub` — GossipSub
- `github.com/multiformats/go-multiaddr` — multiaddr support
- `github.com/ipfs/go-cid` — content identifiers
- `github.com/multiformats/go-multihash` — multihash
- See `go.mod` for the full dependency list
