# Hamta

<p align="center"><strong>Private, serverless messaging for families — no accounts, no central server, end-to-end encrypted.</strong></p>

Hamta is an Android messenger that keeps working when the internet does not. Nearby devices form a Bluetooth LE mesh, remote peers connect directly over the internet through libp2p/ICE, and relay-based messaging is available over Nostr. Messages are end-to-end encrypted and stored locally on the device. No registration, no phone number, no central Hamta server.

Hamta is a continuation of [Zemzeme](https://zemzeme.app), which is a fork of [bitchat](https://github.com/permissionlesstech/bitchat-android) (v1.7.0). The full lineage and credits are preserved below and the project remains under the MIT License.

---

## What Hamta changes

- **No Google Play Services dependency.** Location now comes from the platform `LocationManager`, QR codes are decoded offline with ZXing, and self-updates come only from GitHub Releases (the Play Core / ML Kit / Play Services Location dependencies were removed).
- **Hardened security.**
  - Signed self-updates are verified against the SHA-256 digest published with the release asset before installation.
  - QR verification payloads are validated for protocol version, key/signature sizes, expiry and future-timestamp skew.
  - App Lock attempts and cooldowns are persisted, so brute-forcing a PIN across app restarts is throttled with increasing lockouts.
  - Cleartext traffic is disabled at the manifest level (`usesCleartextTraffic="false"`).
  - Channel encryption no longer keeps plaintext channel passwords in memory; key commitments are compared in constant time.
  - BouncyCastle updated to 1.78.1 (`bcprov-jdk18on`).
- **Neo-morphic UI with the Telegram palette.** A soft, 3D "neo-morphism" look built from bevel strokes instead of blurred shadows (light top-left, dark bottom-right), Windows 11-style rounded corners, the Telegram palette (day: `#3390EC` accent, white surfaces, `#EEFFDE` sent bubbles; night: `#8774E1` accent, `#212121` surfaces, `#2B5278` sent bubbles), Font Awesome icons, a brighter light theme, light/dark themes and animations that follow the system animation scale. Applied across onboarding (permissions, Bluetooth, location), the home list, chat input and bubbles, bottom sheets, the map picker, app lock and numeric keypad.
- **Hamta identity.** New application id `app.hamta.messenger`, app label "Hamta" (display name updated in English and Persian), and project name.
- **Encrypted local message archive.** Chat history is now persisted to a private app file encrypted with AES-256-GCM using a key held in the Android Keystore, hydrated at startup and cleared together with in-memory state on panic clear.

---

## Features

### Messaging
- Text messages with formatting and `@mention` support
- Voice notes (compressed audio)
- Image and file sharing (chunked binary transfer)
- Read receipts and delivery indicators
- Password-protected channels (AES-256-GCM with PBKDF2-derived keys)
- Local chat history, favorites, blocking and contacts

### Transport layers
| Layer | Medium | Internet required |
|---|---|---|
| BLE Mesh | Bluetooth LE | No |
| P2P / ICE | Wi-Fi / Mobile data (libp2p) | Yes |
| Nostr | WebSocket relays | Yes |

All transports can run simultaneously. Hamta routes through whichever paths are available, stores messages for offline peers and syncs via gossip / store-and-forward.

### Location and channels
- Geohash-based public channels (city → country granularity)
- Custom named group chats and geographic group discovery
- Location notes

### Security and privacy
- **Noise Protocol** (`Noise_XX_25519_ChaChaPoly_SHA256`) for peer sessions with rekeying and sliding-window replay protection
- **Ed25519** signed QR identity verification, plus manual fingerprint verification
- Keys stored in `EncryptedSharedPreferences` backed by the Android Keystore (AES-256-GCM / AES-256-SIV)
- PBKDF2-HMAC-SHA256 PIN hashing (100,000 iterations) with persistent lockout policy
- Biometric + PIN app lock (optional)
- No GPS coordinates transmitted — only coarse geohash
- Backups disabled for app data
- No account or phone number required

---

## Architecture

```
┌──────────────────────────────────────────────────────────┐
│                    Jetpack Compose UI                    │
│              (Neo-morphism theme)                       │
├──────────────────────────────────────────────────────────┤
│                      ChatViewModel                       │
├───────────────────┬──────────────────┬───────────────────┤
│     BLE Mesh      │  P2P (libp2p)    │      Nostr        │
│                   │                  │                   │
│ BluetoothMesh     │ P2PTransport     │ NostrTransport    │
│ Service           │ P2PLibraryRepo   │ NostrRelayManager │
│                   │ golib.aar (Go)   │ NostrClient       │
├───────────────────┴──────────────────┴───────────────────┤
│          EncryptionService / NoiseEncryptionService      │
│              Noise XX · Ed25519 · AES-GCM                │
└──────────────────────────────────────────────────────────┘
```

### BLE Mesh
Devices discover each other via BLE advertising and scanning, exchange messages over GATT and relay packets through nearby devices using TTL-based store-and-forward. Duplicate suppression uses a GCS Bloom filter (Gossip Sync).

### P2P Transport (libp2p)
A pre-compiled Go library (`golib.aar`, built with gomobile) wraps [libp2p](https://libp2p.io) for direct connections through NATs (ICE), DHT peer discovery and GossipSub topics. Source: [libp2p/go-libp2p](https://github.com/libp2p/go-libp2p).

### Nostr Transport
Relay-based messaging over WebSocket with signed identities, DMs, geohash channels, optional proof-of-work and fragment reassembly.

### Security modules
- `crypto/EncryptionService` — Ed25519 keys, session facade, panic-mode identity rotation
- `noise/` — Noise XX handshake, transport ciphers, replay window, channel encryption
- `identity/SecureIdentityStateManager` — encrypted identity and verified fingerprints
- `security/AppLockPreferenceManager` — PIN hashing and persistent lockout policy
- `services/VerificationService` — signed QR payload validation
- `update/UpdateManager` — GitHub releases with SHA-256 verification

---

## Requirements

| Requirement | Details |
|---|---|
| Android | 8.0 (API 26) or higher |
| Bluetooth | Bluetooth LE (BLE) capable device |
| JDK | 17 |
| Android SDK | API 35 |

---

## Building from source

```bash
git clone https://github.com/Mzarmehi1390/Hamta.git
cd Hamta

# Debug build
./gradlew assembleDebug

# Unit tests
./gradlew testDebugUnitTest

# Release build (requires signing config in local.properties)
./gradlew assembleRelease
```

### Signing (release)

Create `local.properties` (not committed):

```properties
KEYSTORE_PATH=/path/to/your/keystore.jks
KEYSTORE_PASSWORD=your_keystore_password
KEY_ALIAS=your_key_alias
KEY_PASSWORD=your_key_password
```

### APK splits

| ABI | File suffix |
|---|---|
| arm64-v8a | `...-arm64-v8a-release.apk` |
| armeabi-v7a | `...-armeabi-v7a-release.apk` |
| x86_64 | `...-x86_64-release.apk` |

A GitHub Actions workflow (`.github/workflows/android.yml`) runs unit tests and builds a debug APK on every push / pull request.

---

## Permissions

| Permission | Why |
|---|---|
| `BLUETOOTH_SCAN / CONNECT / ADVERTISE` | BLE mesh discovery and communication |
| `ACCESS_FINE_LOCATION` | Required by Android for BLE scanning and geohash channels |
| `ACCESS_BACKGROUND_LOCATION` | Keep the mesh active while backgrounded |
| `INTERNET` / `ACCESS_NETWORK_STATE` | P2P (libp2p) and Nostr transports |
| `FOREGROUND_SERVICE*` | Background mesh / relay service |
| `RECEIVE_BOOT_COMPLETED` | Restore the service after reboot (if enabled) |
| `POST_NOTIFICATIONS` | Message notifications |
| `CAMERA` | QR code verification |
| `RECORD_AUDIO` | Voice notes |
| `READ_MEDIA_IMAGES / AUDIO / VIDEO` | Media sharing |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Reliable background operation |
| `REQUEST_INSTALL_PACKAGES` | Optional signed self-updates |

Hamta does **not** access contacts, call logs, SMS or any external account.

---

## Getting started

1. Launch Hamta — no registration needed
2. Grant permissions when prompted (Bluetooth, location, notifications)
3. Pick a nickname — used locally and in messages to peers
4. The **Bluetooth** group is the local BLE mesh; nearby Hamta users appear automatically
5. Tap **+** to join a location channel, create or join a group, or scan a QR code
6. Scan a peer's QR code (verification sheet) to confirm their identity

### App Lock (optional)
Settings → App Lock enables PIN + biometric protection. After five wrong PIN attempts the app enters a persisted cooldown that grows with repeated failures.

---

## Project structure

```
app/src/main/java/com/roman/zemzeme/
├── crypto/            Noise facade, Ed25519 identity
├── favorites/         Peer bookmarking & persistence
├── geohash/           Platform location, geohash channels
├── identity/          Encrypted identity storage
├── mesh/              BLE mesh engine (GATT, relay, store-and-forward)
├── model/             Message and packet models
├── net/               Networking helpers and Tor integration
├── noise/             Noise XX sessions, replay protection, channel keys
├── nostr/             Nostr client, relay manager, DM handler
├── onboarding/        First-run flow, permissions, battery
├── p2p/               libp2p/ICE transport, chunk assembler
├── protocol/          Binary protocol, compression, padding
├── security/          App lock manager and PIN policy
├── service/           Foreground mesh service
├── services/          Routing, verification, retention
├── sync/              Gossip sync and GCS filter
├── ui/                Jetpack Compose screens and sheets
│   └── theme/         Neo-morphism palette, shapes, Clay surfaces, Font Awesome icons
├── update/            GitHub release updater with SHA-256 check
└── MainActivity.kt    Entry point, navigation, lifecycle
```

---

## Technology stack

| Component | Library / version |
|---|---|
| UI | Jetpack Compose + Material 3 |
| Font | Nunito (SIL OFL) |
| Icons | Font Awesome Free 6 Solid (SIL OFL) |
| BLE | Nordic Semiconductor BLE 2.6.1 |
| P2P | libp2p (Go via gomobile · golib.aar) |
| Nostr | Custom Kotlin client over OkHttp WebSocket |
| Encryption | BouncyCastle 1.78.1, Google Tink 1.10.0 |
| QR | ZXing 3.5.4 (generation + offline camera decoding) |
| Camera | CameraX 1.5.2 |
| Location | Android platform `LocationManager` |
| Biometric | AndroidX Biometric 1.1.0 |
| Secure storage | AndroidX Security Crypto 1.1.0-beta01 |
| JSON | Gson 2.13.1 |
| Coroutines | Kotlin Coroutines 1.10.2 |

---

## License and credits

Released under the MIT License (see [LICENSE](LICENSE)). Original copyright notices are preserved:

- **[bitchat](https://github.com/permissionlesstech/bitchat-android)** — the original project this codebase is based on (core BLE mesh, Noise integration, gossip relay and original app design).
- **[Zemzeme](https://zemzeme.app)** — the fork that added the libp2p/ICE transport, Nostr layer, channel encryption and the Android UI this project continues from.
- **[libp2p](https://libp2p.io)** — the modular peer-to-peer networking stack powering the P2P/ICE transport.
- **[Protocol Labs](https://protocol.ai)** — creators of libp2p.
- **[Nostr Protocol](https://nostr.com)** — open protocol for decentralised messaging.
- **[Tor Project / Guardian Project](https://guardianproject.info)** — Arti / Tor integration components.
