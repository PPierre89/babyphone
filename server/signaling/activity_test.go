package main

import (
	"bufio"
	"context"
	"errors"
	"net"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

func TestEventLogSurvivesRestartAndCompacts(t *testing.T) {
	dir := t.TempDir()
	log, err := OpenEventLog(dir, 5)
	if err != nil {
		t.Fatal(err)
	}
	for i := 0; i < 23; i++ {
		log.Add(eventConnect, "famille", "appareil", string(rune('a'+i)))
	}
	again, err := OpenEventLog(dir, 5)
	if err != nil {
		t.Fatal(err)
	}
	recent := again.Recent()
	if len(recent) != 5 || recent[0].Detail != "w" || recent[4].Detail != "s" {
		t.Fatalf("journal relu : %+v", recent)
	}
	f, _ := os.Open(filepath.Join(dir, "events.jsonl"))
	defer f.Close()
	lines := 0
	for s := bufio.NewScanner(f); s.Scan(); {
		lines++
	}
	if lines > 10 {
		t.Errorf("fichier jamais compacté : %d lignes", lines)
	}
	if last := again.Last(eventConnect); last.Detail != "w" {
		t.Errorf("dernier événement : %+v", last)
	}
}

func TestStatsPerDay(t *testing.T) {
	dir := t.TempDir()
	stats, _ := OpenStats(dir)
	day := time.Date(2026, 12, 12, 2, 0, 0, 0, time.Local)
	stats.now = func() time.Time { return day }
	stats.Add(statConnection)
	stats.Add(statConnection)
	stats.Add(statAlert)
	stats.Add(statRelay)
	stats.now = func() time.Time { return day.AddDate(0, 0, -100) } // trop ancien : élagué au prochain jour nouveau
	stats.Add(statRefusal)
	stats.now = func() time.Time { return day.AddDate(0, 0, 1) }
	stats.Add(statRefusal)
	if err := stats.Flush(); err != nil {
		t.Fatal(err)
	}
	again, _ := OpenStats(dir)
	again.now = func() time.Time { return day.AddDate(0, 0, 1) }
	last := again.Last(7)
	if len(last) != 7 || last[0].Refusals != 1 || last[1].Connections != 2 || last[1].Alerts != 1 || last[1].Relays != 1 || last[2].Connections != 0 {
		t.Fatalf("statistiques : %+v", last)
	}
	if !again.LastRelay().Equal(day) {
		t.Errorf("dernier relais : %v", again.LastRelay())
	}
	if len(again.days) != 2 {
		t.Errorf("jours conservés : %d", len(again.days))
	}
}

func TestDeviceVersionAndLastSeen(t *testing.T) {
	cfg := testConfig(t, DefaultLimits())
	srv, rt := newTestRuntime(t, cfg)
	stats, _ := OpenStats("")
	rt.hub.stats = stats
	bc, pc, _, p := familyOnline(t, srv)
	_ = pc.CloseNow()

	conn := dialRaw(t, srv, family, p.id)
	nonce := nonceOf(t, conn)
	write(t, conn, Message{Type: "auth", Payload: payload(map[string]string{"signature": p.sign(t, family, nonce), "app": "0.2.0"})})
	if m := read(t, conn); m.Type != "welcome" {
		t.Fatalf("connexion refusée : %+v", m)
	}
	write(t, bc, Message{Type: "alert", Payload: payload(map[string]string{"sealed": "x"})})
	_ = read(t, conn)
	var view DeviceView
	for _, f := range rt.store.Families() {
		for _, d := range f.Devices {
			if d.ID == p.id {
				view = d
			}
		}
	}
	if view.Version != "0.2.0" || view.LastSeen.IsZero() {
		t.Fatalf("version ou dernière connexion absentes : %+v", view)
	}
	if day := stats.Last(1)[0]; day.Connections < 1 || day.Alerts != 1 {
		t.Errorf("statistiques : %+v", day)
	}
	if err := rt.store.Flush(); err != nil {
		t.Fatal(err)
	}
	again, _ := OpenStore(cfg.DataDir)
	if again.families[family].Versions[p.id] != "0.2.0" {
		t.Error("version non conservée sur disque")
	}

	// Une version fantaisiste n'est pas retenue.
	conn2 := dialRaw(t, srv, family, p.id)
	nonce = nonceOf(t, conn2)
	write(t, conn2, Message{Type: "auth", Payload: payload(map[string]string{"signature": p.sign(t, family, nonce), "app": "<script>"})})
	_ = read(t, conn2)
	if rt.store.families[family].Versions[p.id] != "0.2.0" {
		t.Error("version invalide enregistrée")
	}
}

func TestUpdateAvailable(t *testing.T) {
	cases := []struct {
		current, latest string
		want            bool
	}{
		{"0.1.0", "0.1.1", true},
		{"0.1.1", "0.1.1", false},
		{"0.2.0", "0.1.9", false},
		{"0.9.9", "1.0.0", true},
		{"0.0.0-edge.abc", "0.2.0", false},
		{"dev", "0.2.0", false},
		{"0.1.0", "pas-une-version", false},
	}
	for _, c := range cases {
		if got := updateAvailable(c.current, c.latest); got != c.want {
			t.Errorf("updateAvailable(%q, %q) = %v", c.current, c.latest, got)
		}
	}
}

func TestCheckUpdate(t *testing.T) {
	gh := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Header.Get("User-Agent") == "" {
			t.Error("User-Agent absent (exigé par l'API GitHub)")
		}
		_, _ = w.Write([]byte(`{"tag_name":"v0.3.2","name":"Babyphone 0.3.2"}`))
	}))
	defer gh.Close()
	old := releasesURL
	releasesURL = gh.URL
	defer func() { releasesURL = old }()
	latest, err := checkUpdate(context.Background(), gh.Client())
	if err != nil || latest != "0.3.2" {
		t.Fatalf("checkUpdate : %q %v", latest, err)
	}
}

func TestAdminDiagnosticAndStats(t *testing.T) {
	a, rt, c := newTestAdmin(t)
	c.login(a.initialPassword())
	rt.cfg.Domain = "monbebe.duckdns.org"
	rt.cfg.ReverseProxy = true
	rt.public.set(net.ParseIP("203.0.113.7").To4())
	rt.stats, _ = OpenStats("")
	rt.stats.Add(statAlert)
	rt.updates = &updateStatus{}
	rt.updates.set("9.9.9", nil)
	rt.relay = &relayGenerator{limit: maxAllocations}
	rt.cfg.TURNListen, rt.cfg.RelayMinPort, rt.cfg.RelayMaxPort = ":3478", 49160, 49200
	old := version
	version = "0.1.0"
	defer func() { version = old }()
	a.lookupIP = func(context.Context, string) ([]net.IP, error) { return []net.IP{net.ParseIP("203.0.113.7")}, nil }
	a.probe = func(context.Context, string) error { return nil }

	body := c.get("/diagnostic").Body.String()
	for _, want := range []string{"Diagnostic", "monbebe.duckdns.org → 203.0.113.7", "répond, certificat valide", "9.9.9 disponible", "jamais utilisé", "mot de passe initial"} {
		if !strings.Contains(body, want) {
			t.Errorf("diagnostic sans %q", want)
		}
	}

	a.lookupIP = func(context.Context, string) ([]net.IP, error) { return []net.IP{net.ParseIP("198.51.100.1")}, nil }
	a.probe = func(context.Context, string) error { return errors.New("délai dépassé") }
	body = c.get("/diagnostic").Body.String()
	if !strings.Contains(body, "pointe vers 198.51.100.1, la box est en 203.0.113.7") || !strings.Contains(body, "délai dépassé") {
		t.Errorf("diagnostic sans les anomalies :\n%s", body)
	}

	dash := c.get("/").Body.String()
	if !strings.Contains(dash, "Activité des 7 derniers jours") || !strings.Contains(dash, "9.9.9 disponible") {
		t.Error("tableau de bord sans statistiques ou sans mise à jour")
	}
}

func TestAdminEventsFilterAndCSV(t *testing.T) {
	a, rt, c := newTestAdmin(t)
	c.login(a.initialPassword())
	rt.events.Add(eventRefused, "famille-a", "appareil-1", "blocked")
	rt.events.Add(eventSync, "famille-a", "appareil-2", "=HYPERLINK(\"x\")")

	page := c.get("/?kind=" + eventRefused).Body.String()
	if !strings.Contains(page, "blocked") || strings.Contains(page, "HYPERLINK") {
		t.Error("filtre du journal inopérant")
	}
	rec := c.get("/events.csv")
	if rec.Code != http.StatusOK || !strings.HasPrefix(rec.Header().Get("Content-Type"), "text/csv") {
		t.Fatalf("export CSV : %d %s", rec.Code, rec.Header().Get("Content-Type"))
	}
	csv := rec.Body.String()
	if !strings.HasPrefix(csv, "\ufeffDate;") || !strings.Contains(csv, "'=HYPERLINK") {
		t.Errorf("CSV inattendu :\n%s", csv)
	}
	if rec := (&adminClient{t: t, h: a.routes()}).get("/events.csv"); rec.Code != http.StatusSeeOther {
		t.Errorf("export sans session : %d", rec.Code)
	}
}
