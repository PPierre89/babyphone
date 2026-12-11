package main

import (
	"context"
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/sha256"
	"crypto/x509"
	"encoding/json"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"github.com/coder/websocket"
)

const (
	family    = "famille_test1"
	baby      = "bebe_chambre1"
	parent    = "parent_pierre"
	enrollKey = "code-enrolement-de-test"
)

type device struct {
	id  string
	key *ecdsa.PrivateKey
}

func newDevice(t *testing.T, id string) device {
	t.Helper()
	key, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		t.Fatal(err)
	}
	return device{id: id, key: key}
}

func (d device) publicKey(t *testing.T) string {
	t.Helper()
	der, err := x509.MarshalPKIXPublicKey(&d.key.PublicKey)
	if err != nil {
		t.Fatal(err)
	}
	return b64.EncodeToString(der)
}

func (d device) sign(t *testing.T, fam, nonce string) string {
	t.Helper()
	digest := sha256.Sum256(authMessage(fam, d.id, nonce))
	sig, err := ecdsa.SignASN1(rand.Reader, d.key, digest[:])
	if err != nil {
		t.Fatal(err)
	}
	return b64.EncodeToString(sig)
}

func testConfig(t *testing.T, limits Limits) Config {
	return Config{
		DataDir:         t.TempDir(),
		EnrollmentToken: enrollKey,
		TURNSecret:      "secret-turn",
		TURNURLs:        []string{"stun:nas.exemple.fr:3478", "turn:nas.exemple.fr:3478?transport=udp"},
		TURNTTL:         time.Hour,
		AuthTimeout:     2 * time.Second,
		Limits:          limits,
	}
}

func testLogger() *slog.Logger { return slog.New(slog.NewTextHandler(io.Discard, nil)) }

// newTestRuntime démarre la signalisation (sans TLS ni relais) et renvoie de quoi piloter l'administration.
func newTestRuntime(t *testing.T, cfg Config) (*httptest.Server, *Runtime) {
	t.Helper()
	store, err := OpenStore(cfg.DataDir)
	if err != nil {
		t.Fatal(err)
	}
	enroll, err := NewEnrollment(cfg.DataDir, cfg.EnrollmentToken, cfg.EnrollmentClosed)
	if err != nil {
		t.Fatal(err)
	}
	events := NewEventLog(100)
	hub := NewHub(cfg, store, enroll, events, testLogger())
	srv := httptest.NewServer(NewHandler(cfg, hub))
	t.Cleanup(srv.Close)
	return srv, &Runtime{cfg: cfg, started: time.Now(), public: &publicAddress{}, hub: hub, store: store, enroll: enroll, events: events}
}

func newTestServer(t *testing.T, cfg Config) (*httptest.Server, *Store) {
	t.Helper()
	srv, rt := newTestRuntime(t, cfg)
	return srv, rt.store
}

func dialRaw(t *testing.T, srv *httptest.Server, fam, id string) *websocket.Conn {
	t.Helper()
	ctx, cancel := context.WithTimeout(context.Background(), 2*time.Second)
	defer cancel()
	url := "ws" + strings.TrimPrefix(srv.URL, "http") + "/ws?family=" + fam + "&device=" + id
	conn, _, err := websocket.Dial(ctx, url, nil)
	if err != nil {
		t.Fatalf("connexion %s : %v", id, err)
	}
	t.Cleanup(func() { conn.CloseNow() })
	return conn
}

func read(t *testing.T, conn *websocket.Conn) Message {
	t.Helper()
	ctx, cancel := context.WithTimeout(context.Background(), 2*time.Second)
	defer cancel()
	_, data, err := conn.Read(ctx)
	if err != nil {
		t.Fatalf("lecture : %v", err)
	}
	var m Message
	if err := json.Unmarshal(data, &m); err != nil {
		t.Fatalf("JSON : %v", err)
	}
	return m
}

func write(t *testing.T, conn *websocket.Conn, v any) {
	t.Helper()
	data, ok := v.(string)
	if !ok {
		raw, _ := json.Marshal(v)
		data = string(raw)
	}
	if err := conn.Write(context.Background(), websocket.MessageText, []byte(data)); err != nil {
		t.Fatalf("écriture : %v", err)
	}
}

func nonceOf(t *testing.T, conn *websocket.Conn) string {
	t.Helper()
	m := read(t, conn)
	if m.Type != "challenge" {
		t.Fatalf("attendu challenge, reçu %s", m.Type)
	}
	var p struct{ Nonce string }
	_ = json.Unmarshal(m.Payload, &p)
	return p.Nonce
}

func payload(v any) json.RawMessage {
	raw, _ := json.Marshal(v)
	return raw
}

// enroll crée la famille avec le téléphone bébé et renvoie la connexion acceptée et le message welcome.
func enroll(t *testing.T, srv *httptest.Server, d device) (*websocket.Conn, Message) {
	t.Helper()
	conn := dialRaw(t, srv, family, d.id)
	nonce := nonceOf(t, conn)
	write(t, conn, Message{Type: "enroll", Payload: payload(map[string]string{
		"token": enrollKey, "publicKey": d.publicKey(t), "signature": d.sign(t, family, nonce),
	})})
	return conn, read(t, conn)
}

// login authentifie un appareil déjà connu du serveur.
func login(t *testing.T, srv *httptest.Server, fam string, d device) (*websocket.Conn, Message) {
	t.Helper()
	conn := dialRaw(t, srv, fam, d.id)
	nonce := nonceOf(t, conn)
	write(t, conn, Message{Type: "auth", Payload: payload(map[string]string{"signature": d.sign(t, fam, nonce)})})
	return conn, read(t, conn)
}

// family enrôlée avec un bébé et un parent déclaré ; renvoie les deux connexions.
func familyOnline(t *testing.T, srv *httptest.Server) (*websocket.Conn, *websocket.Conn, device, device) {
	t.Helper()
	b, p := newDevice(t, baby), newDevice(t, parent)
	bc, welcome := enroll(t, srv, b)
	if welcome.Type != "welcome" {
		t.Fatalf("enrôlement refusé : %s %s", welcome.Type, welcome.Payload)
	}
	write(t, bc, Message{Type: "sync_devices", Payload: payload(map[string]any{
		"ownerName": "Chambre de test",
		"devices":   []map[string]string{{"id": p.id, "publicKey": p.publicKey(t), "name": "Pierre"}},
	})})
	time.Sleep(50 * time.Millisecond)
	pc, w := login(t, srv, family, p)
	if w.Type != "welcome" {
		t.Fatalf("parent refusé : %s %s", w.Type, w.Payload)
	}
	if joined := read(t, bc); joined.Type != "peer_joined" || joined.From != parent {
		t.Fatalf("peer_joined attendu, reçu %+v", joined)
	}
	return bc, pc, b, p
}

func errorCode(m Message) string {
	var p struct{ Code string }
	_ = json.Unmarshal(m.Payload, &p)
	return p.Code
}

func TestHealthz(t *testing.T) {
	srv, _ := newTestServer(t, testConfig(t, DefaultLimits()))
	resp, err := http.Get(srv.URL + "/healthz")
	if err != nil || resp.StatusCode != http.StatusOK {
		t.Fatalf("healthz : %v %v", err, resp)
	}
}

func TestRejectsInvalidRequests(t *testing.T) {
	srv, _ := newTestServer(t, testConfig(t, DefaultLimits()))
	for _, q := range []string{"family=court&device=" + baby, "family=" + family + "&device=a/../b", ""} {
		resp, err := http.Get(srv.URL + "/ws?" + q)
		if err != nil || resp.StatusCode != http.StatusBadRequest {
			t.Errorf("%q : attendu 400, reçu %v %v", q, err, resp)
		}
	}
}

func TestRejectsBrowserOrigin(t *testing.T) {
	srv, _ := newTestServer(t, testConfig(t, DefaultLimits()))
	req, _ := http.NewRequest(http.MethodGet, srv.URL+"/ws?family="+family+"&device="+baby, nil)
	req.Header.Set("Origin", "https://pirate.example")
	resp, err := http.DefaultClient.Do(req)
	if err != nil || resp.StatusCode != http.StatusForbidden {
		t.Fatalf("attendu 403, reçu %v %v", err, resp)
	}
}

func TestEnrollmentAndWelcome(t *testing.T) {
	srv, store := newTestServer(t, testConfig(t, DefaultLimits()))
	b := newDevice(t, baby)
	_, welcome := enroll(t, srv, b)
	if welcome.Type != "welcome" {
		t.Fatalf("attendu welcome, reçu %s", welcome.Type)
	}
	var w struct {
		Peers      []string
		IceServers []IceServer
	}
	_ = json.Unmarshal(welcome.Payload, &w)
	if len(w.Peers) != 0 || len(w.IceServers) != 2 || w.IceServers[1].Username == "" {
		t.Fatalf("welcome inattendu : %s", welcome.Payload)
	}
	if !store.IsOwner(family, baby) {
		t.Fatal("le téléphone bébé doit être propriétaire de la famille")
	}
	// Le fichier est relu au redémarrage.
	again, err := OpenStore(filepath.Dir(store.path))
	if err != nil || !again.IsOwner(family, baby) {
		t.Fatalf("relecture : %v", err)
	}
}

func TestEnrollmentRefusals(t *testing.T) {
	srv, _ := newTestServer(t, testConfig(t, DefaultLimits()))
	b := newDevice(t, baby)

	conn := dialRaw(t, srv, family, b.id)
	nonce := nonceOf(t, conn)
	write(t, conn, Message{Type: "enroll", Payload: payload(map[string]string{
		"token": "mauvais-code-mauvais", "publicKey": b.publicKey(t), "signature": b.sign(t, family, nonce),
	})})
	if code := errorCode(read(t, conn)); code != "enrollment_refused" {
		t.Fatalf("code faux : attendu enrollment_refused, reçu %q", code)
	}

	// Signature d'un autre nonce : refus.
	conn = dialRaw(t, srv, family, b.id)
	_ = nonceOf(t, conn)
	write(t, conn, Message{Type: "enroll", Payload: payload(map[string]string{
		"token": enrollKey, "publicKey": b.publicKey(t), "signature": b.sign(t, family, "autre"),
	})})
	if code := errorCode(read(t, conn)); code != "unauthorized" {
		t.Fatalf("mauvaise signature : attendu unauthorized, reçu %q", code)
	}

	// Une famille existante ne peut pas être reprise par un autre appareil.
	if _, w := enroll(t, srv, b); w.Type != "welcome" {
		t.Fatal("premier enrôlement refusé")
	}
	if _, w := enroll(t, srv, newDevice(t, baby)); errorCode(w) != "family_exists" {
		t.Fatalf("attendu family_exists, reçu %s", w.Payload)
	}
}

func TestEnrollmentClosedWithoutToken(t *testing.T) {
	cfg := testConfig(t, DefaultLimits())
	cfg.EnrollmentClosed = true
	srv, _ := newTestServer(t, cfg)
	if _, w := enroll(t, srv, newDevice(t, baby)); errorCode(w) != "enrollment_refused" {
		t.Fatalf("attendu enrollment_refused, reçu %s", w.Payload)
	}
}

func TestUnknownDeviceAndWrongKey(t *testing.T) {
	srv, _ := newTestServer(t, testConfig(t, DefaultLimits()))
	if _, w := login(t, srv, family, newDevice(t, parent)); errorCode(w) != "unknown_device" {
		t.Fatalf("attendu unknown_device, reçu %s", w.Payload)
	}
	_, _, _, _ = familyOnline(t, srv)
	// Même identifiant que le parent appairé, mais autre clé : refusé.
	if _, w := login(t, srv, family, newDevice(t, parent)); errorCode(w) != "unauthorized" {
		t.Fatalf("attendu unauthorized, reçu %s", w.Payload)
	}
}

func TestAuthTimeout(t *testing.T) {
	cfg := testConfig(t, DefaultLimits())
	cfg.AuthTimeout = 100 * time.Millisecond
	srv, _ := newTestServer(t, cfg)
	conn := dialRaw(t, srv, family, baby)
	_ = nonceOf(t, conn)
	// Sans réponse au défi, la connexion est fermée par le serveur.
	ctx, cancel := context.WithTimeout(context.Background(), 2*time.Second)
	defer cancel()
	if _, _, err := conn.Read(ctx); err == nil || ctx.Err() != nil {
		t.Fatalf("attendu une fermeture par le serveur, reçu %v", err)
	}
}

func TestRoutingBetweenAuthenticatedDevices(t *testing.T) {
	srv, _ := newTestServer(t, testConfig(t, DefaultLimits()))
	bc, pc, _, _ := familyOnline(t, srv)

	write(t, pc, `{"type":"offer","to":"`+baby+`","from":"usurpateur","payload":{"sealed":"abc"}}`)
	m := read(t, bc)
	if m.Type != "offer" || m.From != parent || string(m.Payload) != `{"sealed":"abc"}` {
		t.Fatalf("relais inattendu : %+v", m)
	}

	write(t, bc, `{"type":"alert","payload":{"sealed":"x"}}`)
	if m := read(t, pc); m.Type != "alert" || m.From != baby {
		t.Fatalf("diffusion inattendue : %+v", m)
	}

	// Niveau sonore pour l'indicateur de bruit : adressé au parent qui l'affiche.
	write(t, bc, `{"type":"level","to":"`+parent+`","payload":{"sealed":"y"}}`)
	if m := read(t, pc); m.Type != "level" || m.From != baby {
		t.Fatalf("niveau non relayé : %+v", m)
	}

	write(t, pc, `{"type":"offer","to":"absent_du_tout"}`)
	if code := errorCode(read(t, pc)); code != "peer_offline" {
		t.Fatalf("attendu peer_offline, reçu %q", code)
	}
}

func TestRejectsUnknownTypes(t *testing.T) {
	srv, _ := newTestServer(t, testConfig(t, DefaultLimits()))
	_, pc, _, _ := familyOnline(t, srv)
	write(t, pc, `{"type":"peers"}`)
	if code := errorCode(read(t, pc)); code != "invalid_message" {
		t.Fatalf("attendu invalid_message, reçu %q", code)
	}
}

func TestOnlyOwnerCanSyncAndRemovedDeviceIsKicked(t *testing.T) {
	srv, store := newTestServer(t, testConfig(t, DefaultLimits()))
	bc, pc, _, p := familyOnline(t, srv)

	// Le parent ne peut pas s'ajouter d'autres appareils.
	write(t, pc, Message{Type: "sync_devices", Payload: payload(map[string]any{"devices": []map[string]string{}})})
	if code := errorCode(read(t, pc)); code != "not_owner" {
		t.Fatalf("attendu not_owner, reçu %q", code)
	}

	// Le bébé retire le parent : il est déconnecté et ne peut plus revenir.
	write(t, bc, Message{Type: "sync_devices", Payload: payload(map[string]any{"devices": []map[string]string{}})})
	ctx, cancel := context.WithTimeout(context.Background(), 2*time.Second)
	defer cancel()
	for {
		if _, _, err := pc.Read(ctx); err != nil {
			break
		}
	}
	if _, ok := store.Key(family, p.id); ok {
		t.Fatal("le parent retiré est encore enregistré")
	}
	if _, w := login(t, srv, family, p); errorCode(w) != "unknown_device" {
		t.Fatalf("attendu unknown_device, reçu %s", w.Payload)
	}
}

func TestOversizedMessageClosesConnection(t *testing.T) {
	limits := DefaultLimits()
	limits.MaxMessageBytes = 1024
	srv, _ := newTestServer(t, testConfig(t, limits))
	_, pc, _, _ := familyOnline(t, srv)
	write(t, pc, `{"type":"alert","payload":"`+strings.Repeat("x", 2048)+`"}`)
	ctx, cancel := context.WithTimeout(context.Background(), 2*time.Second)
	defer cancel()
	if _, _, err := pc.Read(ctx); websocket.CloseStatus(err) != websocket.StatusMessageTooBig {
		t.Fatalf("attendu 1009, reçu %v", err)
	}
}

func TestRateLimit(t *testing.T) {
	limits := DefaultLimits()
	limits.MessagesPerSecond = 1
	limits.Burst = 2
	srv, _ := newTestServer(t, testConfig(t, limits))
	_, pc, _, _ := familyOnline(t, srv)
	for i := 0; i < 5; i++ {
		_ = pc.Write(context.Background(), websocket.MessageText, []byte(`{"type":"status"}`))
	}
	ctx, cancel := context.WithTimeout(context.Background(), 2*time.Second)
	defer cancel()
	for {
		_, _, err := pc.Read(ctx)
		if err != nil {
			if websocket.CloseStatus(err) != websocket.StatusPolicyViolation {
				t.Fatalf("attendu 1008, reçu %v", err)
			}
			return
		}
	}
}

func TestReconnectReplacesOldConnection(t *testing.T) {
	srv, _ := newTestServer(t, testConfig(t, DefaultLimits()))
	_, pc, _, p := familyOnline(t, srv)
	_, w := login(t, srv, family, p)
	if w.Type != "welcome" {
		t.Fatalf("reconnexion refusée : %s", w.Payload)
	}
	ctx, cancel := context.WithTimeout(context.Background(), 2*time.Second)
	defer cancel()
	for {
		if _, _, err := pc.Read(ctx); err != nil {
			return // l'ancienne connexion a été fermée
		}
	}
}

func TestTurnCredentials(t *testing.T) {
	now := time.Unix(1_800_000_000, 0)
	servers := turnCredentials("s3cret", []string{"stun:a:3478", "turn:a:3478"}, parent, now, time.Hour)
	if len(servers) != 2 || servers[1].Username != "1800003600:"+parent || servers[1].Credential == "" || servers[0].Username != "" {
		t.Fatalf("identifiants inattendus : %+v", servers)
	}
	if len(turnCredentials("", []string{"turn:a"}, parent, now, time.Hour)) != 0 {
		t.Fatal("sans secret, aucun serveur ne doit être annoncé")
	}
}

func TestConfigFromEnv(t *testing.T) {
	t.Setenv("ENROLLMENT_TOKEN", "court")
	if _, err := configFromEnv(); err == nil {
		t.Error("un code d'enrôlement trop court doit être refusé")
	}
	t.Setenv("ENROLLMENT_TOKEN", "un-code-assez-long-pour-etre-sur")
	t.Setenv("TURN_URLS", "turn:nas:3478")
	t.Setenv("TURN_SECRET", "")
	if _, err := configFromEnv(); err == nil {
		t.Error("TURN_URLS sans TURN_SECRET doit être refusé")
	}
	t.Setenv("TURN_URLS", "http://nas")
	t.Setenv("TURN_SECRET", "x")
	if _, err := configFromEnv(); err == nil {
		t.Error("une adresse TURN invalide doit être refusée")
	}
	t.Setenv("TURN_URLS", "")
	cfg, err := configFromEnv()
	if err != nil || cfg.DataDir != "/data" {
		t.Errorf("configuration par défaut : %v %+v", err, cfg)
	}
}
