package golib

import (
	"crypto/ed25519"
	"crypto/rand"
	"encoding/base64"
	"fmt"

	"github.com/libp2p/go-libp2p/core/crypto"
	"github.com/libp2p/go-libp2p/core/peer"
)

// GenerateKeyPair generates a new Ed25519 key pair. Returns base64-encoded
// private key and the corresponding peer ID.
func GenerateKeyPair() (string, error) {
	priv, _, err := crypto.GenerateEd25519Key(rand.Reader)
	if err != nil {
		return "", fmt.Errorf("key generation failed: %w", err)
	}

	raw, err := crypto.MarshalPrivateKey(priv)
	if err != nil {
		return "", fmt.Errorf("marshal failed: %w", err)
	}

	pid, err := peer.IDFromPrivateKey(priv)
	if err != nil {
		return "", fmt.Errorf("peer ID derivation failed: %w", err)
	}

	privB64 := base64.StdEncoding.EncodeToString(raw)
	return privB64 + " " + pid.String(), nil
}

// GenerateNewKey generates a new Ed25519 private key and returns it base64-encoded.
func GenerateNewKey() (string, error) {
	priv, _, err := crypto.GenerateEd25519Key(rand.Reader)
	if err != nil {
		return "", err
	}
	raw, err := crypto.MarshalPrivateKey(priv)
	if err != nil {
		return "", err
	}
	return base64.StdEncoding.EncodeToString(raw), nil
}

// GetPeerIDFromKey derives a peer ID from a base64-encoded private key.
func GetPeerIDFromKey(keyBase64 string) (string, error) {
	priv, err := PrivateKeyFromBase64(keyBase64)
	if err != nil {
		return "", err
	}
	pid, err := peer.IDFromPrivateKey(priv)
	if err != nil {
		return "", err
	}
	return pid.String(), nil
}

// PeerIDFromBase64Key derives a peer ID from a base64-encoded private key.
// Alias for GetPeerIDFromKey for gomobile compatibility.
func PeerIDFromBase64Key(keyBase64 string) string {
	id, err := GetPeerIDFromKey(keyBase64)
	if err != nil {
		return ""
	}
	return id
}

// PeerIDFromPrivateKey derives a peer ID from a libp2p crypto private key.
func PeerIDFromPrivateKey(priv crypto.PrivKey) (string, error) {
	pid, err := peer.IDFromPrivateKey(priv)
	if err != nil {
		return "", err
	}
	return pid.String(), nil
}

// PrivateKeyFromBase64 decodes a base64-encoded private key into a
// libp2p crypto.PrivKey.
func PrivateKeyFromBase64(keyBase64 string) (crypto.PrivKey, error) {
	raw, err := base64.StdEncoding.DecodeString(keyBase64)
	if err != nil {
		// Try URL-safe base64.
		raw, err = base64.URLEncoding.DecodeString(keyBase64)
		if err != nil {
			return nil, fmt.Errorf("invalid base64 key: %w", err)
		}
	}

	priv, err := crypto.UnmarshalPrivateKey(raw)
	if err != nil {
		// Try raw Ed25519 seed (32 bytes).
		if len(raw) == ed25519.SeedSize {
			edKey := ed25519.NewKeyFromSeed(raw)
			priv, _, err = crypto.KeyPairFromStdKey(&edKey)
			if err != nil {
				return nil, fmt.Errorf("ed25519 seed conversion failed: %w", err)
			}
			return priv, nil
		}
		return nil, fmt.Errorf("unmarshal failed: %w", err)
	}
	return priv, nil
}
