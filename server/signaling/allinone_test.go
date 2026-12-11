package main

import (
	"bytes"
	"context"
	"net"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"testing"
	"time"

	"github.com/pion/turn/v4"
)

func TestEnrollmentCodeFormat(t *testing.T) {
	code := newEnrollmentCode()
	if !regexp.MustCompile(`^[0-9A-HJKMNP-TV-Z]{5}(-[0-9A-HJKMNP-TV-Z]{5}){4}$`).MatchString(code) {
		t.Fatalf("format inattendu : %q", code)
	}
	if newEnrollmentCode() == code {
		t.Fatal("deux codes identiques")
	}
	if got := normalizeCode(" 7kq4m-2xdpa\tO1Il "); got != "7KQ4M2XDPA0111" {
		t.Fatalf("normalisation : %q", got)
	}
}

func TestSecretsAreGeneratedOnceAndKept(t *testing.T) {
	dir := t.TempDir()
	cfg := Config{DataDir: dir, EnrollmentFile: "enrollment-code.txt", TURNListen: ":3478"}
	if err := prepareSecrets(&cfg); err != nil {
		t.Fatal(err)
	}
	if cfg.EnrollmentToken == "" || cfg.TURNSecret == "" {
		t.Fatalf("secrets absents : %+v", cfg)
	}
	info, err := os.Stat(filepath.Join(dir, "turn-secret.txt"))
	if err != nil || info.Mode().Perm() != 0o600 {
		t.Fatalf("droits du secret : %v %v", err, info)
	}
	again := Config{DataDir: dir, EnrollmentFile: "enrollment-code.txt", TURNListen: ":3478"}
	if err := prepareSecrets(&again); err != nil {
		t.Fatal(err)
	}
	if again.EnrollmentToken != cfg.EnrollmentToken || again.TURNSecret != cfg.TURNSecret {
		t.Fatal("les secrets doivent survivre à un redémarrage")
	}
}

func TestConfigWithDomainOnly(t *testing.T) {
	t.Setenv("DOMAIN", "MonBebe.duckdns.org")
	t.Setenv("DUCKDNS_TOKEN", "jeton")
	cfg, err := configFromEnv()
	if err != nil {
		t.Fatal(err)
	}
	if cfg.Domain != "monbebe.duckdns.org" || cfg.TURNListen != ":3478" || cfg.EnrollmentFile == "" {
		t.Fatalf("configuration inattendue : %+v", cfg)
	}
	want := []string{"stun:monbebe.duckdns.org:3478", "turn:monbebe.duckdns.org:3478?transport=udp"}
	if strings.Join(cfg.TURNURLs, ",") != strings.Join(want, ",") {
		t.Fatalf("adresses TURN : %v", cfg.TURNURLs)
	}

	t.Setenv("DOMAIN", "https://monbebe.duckdns.org")
	if _, err := configFromEnv(); err == nil {
		t.Error("un DOMAIN avec https:// doit être refusé")
	}
	t.Setenv("DOMAIN", "bebe.example.fr")
	if _, err := configFromEnv(); err == nil {
		t.Error("DUCKDNS_TOKEN sans domaine DuckDNS doit être refusé")
	}
	t.Setenv("DUCKDNS_TOKEN", "")
	t.Setenv("RELAY_PORTS", "50000-49000")
	if _, err := configFromEnv(); err == nil {
		t.Error("une plage de ports inversée doit être refusée")
	}
	t.Setenv("RELAY_PORTS", "50000-50010")
	t.Setenv("ENROLLMENT_CLOSED", "true")
	cfg, err = configFromEnv()
	if err != nil || cfg.RelayMinPort != 50000 || cfg.EnrollmentToken != "" || cfg.EnrollmentFile != "" {
		t.Fatalf("plage ou enrôlement fermé : %v %+v", err, cfg)
	}
	t.Setenv("TURN_DISABLED", "true")
	if cfg, _ := configFromEnv(); cfg.TURNListen != "" || len(cfg.TURNURLs) != 0 {
		t.Fatal("TURN_DISABLED doit couper le relais")
	}
}

func TestEnrollmentCodeIsTolerant(t *testing.T) {
	cfg := testConfig(t, DefaultLimits())
	cfg.EnrollmentToken = "7KQ4M-2XDPA-9FTHZ-W6CNB-R5EJ1"
	srv, _ := newTestServer(t, cfg)
	b := newDevice(t, baby)
	conn := dialRaw(t, srv, family, b.id)
	nonce := nonceOf(t, conn)
	write(t, conn, Message{Type: "enroll", Payload: payload(map[string]string{
		"token": "7kq4m 2xdpa 9fthz w6cnb r5ejl", "publicKey": b.publicKey(t), "signature": b.sign(t, family, nonce),
	})})
	if m := read(t, conn); m.Type != "welcome" {
		t.Fatalf("code saisi en minuscules refusé : %s", m.Payload)
	}
}

func TestPeerFilter(t *testing.T) {
	cases := map[string]bool{
		"8.8.8.8":         true,
		"192.168.1.20":    true, // téléphone bébé sur le Wi-Fi
		"10.0.0.5":        true,
		"127.0.0.1":       false,
		"172.17.0.2":      false, // réseau Docker du NAS
		"169.254.1.1":     false,
		"100.64.3.4":      false,
		"224.0.0.251":     false,
		"0.0.0.0":         false,
		"255.255.255.255": false,
		"2001:db8::1":     false,
	}
	for ip, want := range cases {
		if got := allowPeer(nil, net.ParseIP(ip)); got != want {
			t.Errorf("%s : attendu %v, obtenu %v", ip, want, got)
		}
	}
}

func TestDuckDNSUpdate(t *testing.T) {
	var query string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		query = r.URL.RawQuery
		if r.URL.Query().Get("token") != "bon" {
			_, _ = w.Write([]byte("KO"))
			return
		}
		_, _ = w.Write([]byte("OK\n203.0.113.9\n\nUPDATED"))
	}))
	defer srv.Close()
	ip, err := updateDuckDNS(context.Background(), srv.Client(), srv.URL, "monbebe.duckdns.org", "bon")
	if err != nil || ip.String() != "203.0.113.9" {
		t.Fatalf("mise à jour : %v %v", ip, err)
	}
	if !strings.Contains(query, "domains=monbebe&") {
		t.Fatalf("sous-domaine attendu sans .duckdns.org : %s", query)
	}
	if _, err := updateDuckDNS(context.Background(), srv.Client(), srv.URL, "monbebe.duckdns.org", "mauvais"); err == nil {
		t.Fatal("un refus de DuckDNS doit être signalé")
	}
}

// Le relais intégré accepte les identifiants délivrés dans welcome et annonce l'adresse publique.
func TestEmbeddedTURNAllocation(t *testing.T) {
	cfg := Config{Domain: "monbebe.duckdns.org", TURNListen: "127.0.0.1:0", TURNSecret: "secret-de-test", RelayMinPort: 50100, RelayMaxPort: 50110}
	public := &publicAddress{}
	public.set(net.ParseIP("203.0.113.7").To4())
	logger := testLogger()

	// Port libre choisi par le système : on le retrouve après coup.
	probe, err := net.ListenPacket("udp4", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	cfg.TURNListen = probe.LocalAddr().String()
	_ = probe.Close()
	server, err := startTURN(cfg, public, logger)
	if err != nil {
		t.Fatal(err)
	}
	defer server.Close()

	creds := turnCredentials(cfg.TURNSecret, []string{"turn:x"}, parent, time.Now(), time.Hour)[0]
	conn, err := net.ListenPacket("udp4", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	client, err := turn.NewClient(&turn.ClientConfig{
		STUNServerAddr: cfg.TURNListen,
		TURNServerAddr: cfg.TURNListen,
		Conn:           conn,
		Username:       creds.Username,
		Password:       creds.Credential,
		Realm:          cfg.Domain,
	})
	if err != nil {
		t.Fatal(err)
	}
	defer client.Close()
	if err := client.Listen(); err != nil {
		t.Fatal(err)
	}
	relay, err := client.Allocate()
	if err != nil {
		t.Fatalf("allocation refusée : %v", err)
	}
	defer relay.Close()
	addr := relay.LocalAddr().(*net.UDPAddr)
	if addr.IP.String() != "203.0.113.7" || addr.Port < 50100 || addr.Port > 50110 {
		t.Fatalf("adresse relais inattendue : %v", addr)
	}

	// Mauvais mot de passe : refusé.
	conn2, _ := net.ListenPacket("udp4", "127.0.0.1:0")
	bad, _ := turn.NewClient(&turn.ClientConfig{TURNServerAddr: cfg.TURNListen, Conn: conn2, Username: creds.Username, Password: "faux", Realm: cfg.Domain})
	defer bad.Close()
	_ = bad.Listen()
	if r, err := bad.Allocate(); err == nil {
		r.Close()
		t.Fatal("allocation acceptée avec un mauvais mot de passe")
	}
}

func TestBanner(t *testing.T) {
	var out bytes.Buffer
	printBanner(&out, Config{Domain: "monbebe.duckdns.org", EnrollmentToken: "7KQ4M-2XDPA", TURNListen: ":3478", RelayMinPort: 49160, RelayMaxPort: 49200})
	for _, want := range []string{"monbebe.duckdns.org", "7KQ4M-2XDPA", "49160-49200"} {
		if !strings.Contains(out.String(), want) {
			t.Errorf("bannière sans %q :\n%s", want, out.String())
		}
	}
}
