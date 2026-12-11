package main

import (
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/hmac"
	"crypto/rand"
	"crypto/sha1" //nolint:gosec // imposé par le format d'identifiants temporaires de TURN (RFC 8489 / coturn)
	"crypto/sha256"
	"crypto/subtle"
	"crypto/x509"
	"encoding/base64"
	"fmt"
	"strings"
	"time"
)

var b64 = base64.RawURLEncoding

// newNonce renvoie un défi aléatoire de 256 bits.
func newNonce() string {
	buf := make([]byte, 32)
	if _, err := rand.Read(buf); err != nil {
		panic(err)
	}
	return b64.EncodeToString(buf)
}

// authMessage est le texte signé par l'appareil ; même format que Secrets.authMessage côté Android.
func authMessage(family, device, nonce string) []byte {
	return []byte("babyphone-auth-v1\n" + family + "\n" + device + "\n" + nonce)
}

// parseKey décode une clé publique X.509 ECDSA P-256 (format de l'Android Keystore).
func parseKey(encoded string) (*ecdsa.PublicKey, error) {
	der, err := b64.DecodeString(encoded)
	if err != nil {
		return nil, err
	}
	key, err := x509.ParsePKIXPublicKey(der)
	if err != nil {
		return nil, err
	}
	ec, ok := key.(*ecdsa.PublicKey)
	if !ok || ec.Curve != elliptic.P256() {
		return nil, fmt.Errorf("clé non ECDSA P-256")
	}
	return ec, nil
}

// verifySignature vérifie une signature ECDSA/SHA-256 au format DER.
func verifySignature(encodedKey, family, device, nonce, encodedSig string) bool {
	key, err := parseKey(encodedKey)
	if err != nil {
		return false
	}
	sig, err := b64.DecodeString(encodedSig)
	if err != nil {
		return false
	}
	digest := sha256.Sum256(authMessage(family, device, nonce))
	return ecdsa.VerifyASN1(key, digest[:], sig)
}

// sameSecret compare deux secrets en temps constant.
func sameSecret(a, b string) bool {
	return a != "" && b != "" && subtle.ConstantTimeCompare([]byte(a), []byte(b)) == 1
}

// IceServer est transmis aux appareils dans le message welcome.
type IceServer struct {
	URLs       []string `json:"urls"`
	Username   string   `json:"username,omitempty"`
	Credential string   `json:"credential,omitempty"`
}

// turnCredentials calcule des identifiants TURN temporaires (« REST API » de coturn) :
// nom = expiration:appareil, mot de passe = base64(HMAC-SHA1(secret, nom)).
func turnCredentials(secret string, urls []string, device string, now time.Time, ttl time.Duration) []IceServer {
	if secret == "" || len(urls) == 0 {
		return []IceServer{}
	}
	username := fmt.Sprintf("%d:%s", now.Add(ttl).Unix(), device)
	mac := hmac.New(sha1.New, []byte(secret))
	mac.Write([]byte(username))
	credential := base64.StdEncoding.EncodeToString(mac.Sum(nil))
	var stun, turn []string
	for _, u := range urls {
		if strings.HasPrefix(u, "stun:") {
			stun = append(stun, u)
		} else {
			turn = append(turn, u)
		}
	}
	servers := []IceServer{}
	if len(stun) > 0 {
		servers = append(servers, IceServer{URLs: stun})
	}
	if len(turn) > 0 {
		servers = append(servers, IceServer{URLs: turn, Username: username, Credential: credential})
	}
	return servers
}
