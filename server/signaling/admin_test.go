package main

import (
	"bytes"
	"net"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"testing"
	"time"

	"golang.org/x/time/rate"
)

type adminClient struct {
	t      *testing.T
	h      http.Handler
	cookie *http.Cookie
	csrf   string
}

var lastSignaling *httptest.Server

func init() { adminBcryptCost = 4 } // bcrypt.MinCost : tests rapides

func newTestAdmin(t *testing.T) (*Admin, *Runtime, *adminClient) {
	t.Helper()
	return newTestAdminWith(t, enrollKey)
}

// newTestAdminWith : code d'enrôlement imposé (comme ENROLLMENT_TOKEN), ou "" pour un code généré.
func newTestAdminWith(t *testing.T, code string) (*Admin, *Runtime, *adminClient) {
	t.Helper()
	cfg := testConfig(t, DefaultLimits())
	cfg.EnrollmentToken = code
	cfg.AdminAddr = ":8081"
	srv, rt := newTestRuntime(t, cfg)
	lastSignaling = srv
	a, err := newAdmin(rt, testLogger())
	if err != nil {
		t.Fatal(err)
	}
	a.logins = rate.NewLimiter(rate.Inf, 0) // limites testées à part (TestAdminLoginRateLimit, TestAdminLoginLimitPerAddress)
	a.ipRate = rate.Inf
	a.gateways = nil
	a.requireChange = false // testé à part (TestAdminRequiresInitialPasswordChange)
	return a, rt, &adminClient{t: t, h: a.routes()}
}

func (c *adminClient) do(method, path string, form url.Values, remote string) *httptest.ResponseRecorder {
	c.t.Helper()
	var body *strings.Reader
	if form != nil {
		body = strings.NewReader(form.Encode())
	} else {
		body = strings.NewReader("")
	}
	req := httptest.NewRequest(method, "https://nas.local"+path, body)
	req.RemoteAddr = remote
	if form != nil {
		req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	}
	if c.cookie != nil {
		req.AddCookie(c.cookie)
	}
	rec := httptest.NewRecorder()
	c.h.ServeHTTP(rec, req)
	return rec
}

func (c *adminClient) get(path string) *httptest.ResponseRecorder {
	return c.do(http.MethodGet, path, nil, "192.168.1.10:50000")
}

func (c *adminClient) post(path string, form url.Values) *httptest.ResponseRecorder {
	if form.Get("csrf") == "" && c.csrf != "" {
		form.Set("csrf", c.csrf)
	}
	return c.do(http.MethodPost, path, form, "192.168.1.10:50000")
}

var csrfPattern = regexp.MustCompile(`name="csrf" value="([^"]+)"`)

func (c *adminClient) login(password string) {
	c.t.Helper()
	rec := c.post("/login", url.Values{"password": {password}})
	if rec.Code != http.StatusSeeOther {
		c.t.Fatalf("connexion refusée : %d %s", rec.Code, rec.Body.String())
	}
	for _, ck := range rec.Result().Cookies() {
		if ck.Name == sessionCookie {
			c.cookie = ck
			if !ck.Secure || !ck.HttpOnly || ck.SameSite != http.SameSiteStrictMode {
				c.t.Fatalf("cookie de session mal protégé : %+v", ck)
			}
		}
	}
	page := c.get("/")
	if page.Code == http.StatusSeeOther { // mot de passe initial à remplacer : le jeton est sur la page du mot de passe
		page = c.get(page.Header().Get("Location"))
	}
	m := csrfPattern.FindStringSubmatch(page.Body.String())
	if m == nil {
		c.t.Fatalf("jeton anti-CSRF absent du tableau de bord")
	}
	c.csrf = m[1]
}

func TestAdminRefusesOutsideLAN(t *testing.T) {
	_, _, c := newTestAdmin(t)
	for _, remote := range []string{"8.8.8.8:1234", "100.64.1.2:1234", "[2001:db8::1]:1234"} {
		if rec := c.do(http.MethodGet, "/login", nil, remote); rec.Code != http.StatusForbidden {
			t.Errorf("%s : attendu 403, reçu %d", remote, rec.Code)
		}
	}
	for _, remote := range []string{"192.168.1.10:1", "10.0.0.2:1", "172.17.0.1:1", "127.0.0.1:1", "[fd00::1]:1"} {
		if rec := c.do(http.MethodGet, "/login", nil, remote); rec.Code != http.StatusOK {
			t.Errorf("%s : attendu 200, reçu %d", remote, rec.Code)
		}
	}
}

func TestAdminLoginAndHeaders(t *testing.T) {
	a, _, c := newTestAdmin(t)
	initial := a.initialPassword()
	if len(initial) != 23 {
		t.Fatalf("mot de passe initial inattendu : %q", initial)
	}
	// Au redémarrage, le mot de passe initial est toujours affiché tant qu'il n'a pas été changé.
	if again, err := newAdmin(a.rt, testLogger()); err != nil || again.initialPassword() != initial {
		t.Fatalf("mot de passe initial perdu au redémarrage : %v", err)
	}
	if rec := c.get("/"); rec.Code != http.StatusSeeOther || rec.Header().Get("Location") != "/login" {
		t.Fatalf("sans session, attendu une redirection vers /login : %d", rec.Code)
	}
	if rec := c.post("/login", url.Values{"password": {"mauvais"}}); rec.Code != http.StatusUnauthorized {
		t.Fatalf("mauvais mot de passe : attendu 401, reçu %d", rec.Code)
	}
	c.login(initial)
	rec := c.get("/")
	if rec.Code != http.StatusOK || !strings.Contains(rec.Body.String(), "Mot de passe initial toujours en place") {
		t.Fatalf("tableau de bord inattendu : %d", rec.Code)
	}
	csp := rec.Header().Get("Content-Security-Policy")
	if !strings.Contains(csp, "default-src 'none'") || rec.Header().Get("X-Frame-Options") != "DENY" {
		t.Fatalf("en-têtes de sécurité absents : %v", rec.Header())
	}
	if strings.Contains(rec.Body.String(), "<script") {
		t.Fatal("l'administration ne doit contenir aucun script")
	}
}

func TestAdminLoginRateLimit(t *testing.T) {
	a, _, c := newTestAdmin(t)
	a.logins = rate.NewLimiter(rate.Every(time.Minute), 5)
	for i := 0; i < 5; i++ {
		if rec := c.post("/login", url.Values{"password": {"essai"}}); rec.Code != http.StatusUnauthorized {
			t.Fatalf("essai %d : attendu 401, reçu %d", i, rec.Code)
		}
	}
	// Même le bon mot de passe attend : on ne peut pas deviner au rythme de la machine.
	if rec := c.post("/login", url.Values{"password": {a.initialPassword()}}); rec.Code != http.StatusTooManyRequests {
		t.Fatalf("attendu 429 après 5 échecs, reçu %d", rec.Code)
	}
}

func TestAdminActionsNeedCSRF(t *testing.T) {
	a, rt, c := newTestAdminWith(t, "")
	c.login(a.initialPassword())
	code, _, _ := rt.enroll.Snapshot()
	if rec := c.do(http.MethodPost, "/enrollment", url.Values{"action": {"code"}, "csrf": {"faux"}}, "192.168.1.10:1"); rec.Code != http.StatusForbidden {
		t.Fatalf("action sans bon jeton : attendu 403, reçu %d", rec.Code)
	}
	if now, _, _ := rt.enroll.Snapshot(); now != code {
		t.Fatal("le code ne doit pas changer sans jeton valide")
	}
	if rec := c.post("/enrollment", url.Values{"action": {"code"}}); rec.Code != http.StatusSeeOther || !strings.HasSuffix(rec.Header().Get("Location"), "msg=code") {
		t.Fatalf("nouveau code : %d %s", rec.Code, rec.Header().Get("Location"))
	}
	if now, _, _ := rt.enroll.Snapshot(); now == code {
		t.Fatal("le code aurait dû changer")
	}
	c.post("/enrollment", url.Values{"action": {"close"}})
	if _, open, _ := rt.enroll.Snapshot(); open {
		t.Fatal("l'enrôlement aurait dû être fermé")
	}

	// Code imposé par l'environnement : l'administration le signale au lieu de le changer.
	b, rt2, c2 := newTestAdmin(t)
	c2.login(b.initialPassword())
	if rec := c2.post("/enrollment", url.Values{"action": {"code"}}); !strings.HasSuffix(rec.Header().Get("Location"), "msg=fixed") {
		t.Fatalf("code imposé : attendu msg=fixed, reçu %s", rec.Header().Get("Location"))
	}
	if code, _, fixed := rt2.enroll.Snapshot(); code != enrollKey || !fixed {
		t.Fatal("un code imposé ne doit pas changer")
	}
}

func TestAdminQRCode(t *testing.T) {
	a, rt, c := newTestAdmin(t)
	if rec := c.get("/enrollment.png"); rec.Code != http.StatusSeeOther {
		t.Fatalf("QR code sans session : attendu une redirection, reçu %d", rec.Code)
	}
	c.login(a.initialPassword())
	rt.cfg.Domain = "monbebe.duckdns.org"
	rec := c.get("/enrollment.png")
	if rec.Code != http.StatusOK || !bytes.HasPrefix(rec.Body.Bytes(), []byte("\x89PNG")) {
		t.Fatalf("QR code : %d", rec.Code)
	}
	code, _, _ := rt.enroll.Snapshot()
	uri := enrollmentURI("monbebe.duckdns.org", code)
	if !strings.HasPrefix(uri, "babyphone://enroll?") || !strings.Contains(uri, "srv=monbebe.duckdns.org") || !strings.Contains(uri, "v=1") {
		t.Fatalf("lien d'enrôlement inattendu : %s", uri)
	}
}

func TestAdminShowsProxyCertificate(t *testing.T) {
	a, rt, c := newTestAdmin(t)
	c.login(a.initialPassword())
	rt.cfg.Domain = "monbebe.duckdns.org"
	if body := c.get("/").Body.String(); !strings.Contains(body, "pas encore obtenu") {
		t.Fatal("sans certificat ni proxy, le tableau de bord doit le signaler")
	}
	rt.cfg.ReverseProxy = true
	body := c.get("/").Body.String()
	if !strings.Contains(body, "fourni par le proxy inverse") || strings.Contains(body, "pas encore obtenu") {
		t.Fatalf("derrière un proxy inverse, le certificat n'est pas à obtenir :\n%s", body)
	}
}

func TestAdminBlocksAndDeletes(t *testing.T) {
	a, rt, c := newTestAdmin(t)
	ws := lastSignaling
	_, _, _, p := familyOnline(t, ws)
	c.login(a.initialPassword())

	page := c.get("/").Body.String()
	if !strings.Contains(page, "Chambre de test") || !strings.Contains(page, "Pierre") {
		t.Fatalf("les noms envoyés par le téléphone bébé doivent apparaître :\n%s", page)
	}

	c.post("/device", url.Values{"action": {"block"}, "family": {family}, "device": {parent}})
	if !rt.store.IsBlocked(family, parent) {
		t.Fatal("le parent aurait dû être bloqué")
	}
	if _, w := login(t, ws, family, p); errorCode(w) != "blocked" {
		t.Fatalf("un appareil bloqué doit être refusé, reçu %s", w.Payload)
	}
	c.post("/device", url.Values{"action": {"unblock"}, "family": {family}, "device": {parent}})
	if rt.store.IsBlocked(family, parent) {
		t.Fatal("le parent aurait dû être débloqué")
	}

	if rec := c.post("/family/delete", url.Values{"family": {family}}); !strings.HasSuffix(rec.Header().Get("Location"), "msg=confirm") {
		t.Fatal("la suppression exige la case de confirmation")
	}
	c.post("/family/delete", url.Values{"family": {family}, "confirm": {"on"}})
	if len(rt.store.Families()) != 0 {
		t.Fatal("la famille aurait dû être supprimée")
	}
	if _, w := login(t, ws, family, p); errorCode(w) != "unknown_device" {
		t.Fatalf("après suppression, attendu unknown_device, reçu %s", w.Payload)
	}
}

func TestAdminPasswordChange(t *testing.T) {
	a, rt, c := newTestAdmin(t)
	initial := a.initialPassword()
	c.login(initial)
	if rec := c.post("/password", url.Values{"current": {"faux"}, "new": {"nouveau-mot-de-passe"}, "confirm": {"nouveau-mot-de-passe"}}); rec.Code != http.StatusBadRequest {
		t.Fatalf("mot de passe actuel faux : attendu 400, reçu %d", rec.Code)
	}
	if rec := c.post("/password", url.Values{"current": {initial}, "new": {"court"}, "confirm": {"court"}}); rec.Code != http.StatusBadRequest {
		t.Fatalf("mot de passe trop court : attendu 400, reçu %d", rec.Code)
	}
	if rec := c.post("/password", url.Values{"current": {initial}, "new": {"nouveau-mot-de-passe"}, "confirm": {"nouveau-mot-de-passe"}}); rec.Code != http.StatusSeeOther {
		t.Fatalf("changement refusé : %d %s", rec.Code, rec.Body.String())
	}
	if a.initialPassword() != "" {
		t.Fatal("le mot de passe initial ne doit plus être affiché")
	}
	if _, err := os.Stat(filepath.Join(rt.cfg.DataDir, "admin-password-initial.txt")); !os.IsNotExist(err) {
		t.Fatal("le fichier du mot de passe initial doit disparaître")
	}
	// Les sessions ouvertes sont fermées ; l'ancien mot de passe ne marche plus.
	if rec := c.get("/"); rec.Code != http.StatusSeeOther {
		t.Fatal("la session aurait dû être fermée")
	}
	if rec := c.post("/login", url.Values{"password": {initial}}); rec.Code != http.StatusUnauthorized {
		t.Fatal("l'ancien mot de passe ne doit plus fonctionner")
	}
	c.login("nouveau-mot-de-passe")

	// Au redémarrage : même mot de passe, même certificat.
	again, err := newAdmin(rt, testLogger())
	if err != nil || again.initialPassword() != "" || again.fingerprint != a.fingerprint {
		t.Fatalf("relecture : %v", err)
	}
}

func TestFrenchFormatting(t *testing.T) {
	if got := frenchDuration(26*time.Hour + 5*time.Minute); got != "1 j 2 h" {
		t.Errorf("durée : %q", got)
	}
	if got := frenchDuration(65 * time.Minute); got != "1 h 05 min" {
		t.Errorf("durée : %q", got)
	}
	old := time.Date(2026, 3, 4, 10, 30, 0, 0, time.Local)
	if got := frenchTime(old); got != "4 mars 2026, 10:30" {
		t.Errorf("date : %q", got)
	}
}

func TestAdminRefusesProxiedAndDockerRelayed(t *testing.T) {
	a, _, c := newTestAdmin(t)
	a.gateways = []net.IP{net.ParseIP("172.18.0.1")}
	// Relayée par le proxy de ports de Docker : l'adresse est celle de la passerelle, l'origine est inconnue.
	if rec := c.do(http.MethodGet, "/login", nil, "172.18.0.1:4000"); rec.Code != http.StatusForbidden {
		t.Errorf("passerelle Docker : attendu 403, reçu %d", rec.Code)
	}
	// Relayée par un proxy inverse : refusée même depuis une adresse privée.
	for _, h := range []string{"X-Forwarded-For", "X-Real-Ip", "Forwarded"} {
		req := httptest.NewRequest(http.MethodGet, "https://nas.local/login", nil)
		req.RemoteAddr = "172.18.0.7:4000"
		req.Header.Set(h, "203.0.113.9")
		rec := httptest.NewRecorder()
		c.h.ServeHTTP(rec, req)
		if rec.Code != http.StatusForbidden {
			t.Errorf("%s : attendu 403, reçu %d", h, rec.Code)
		}
	}
	// Un appareil du Wi-Fi reste accepté.
	if rec := c.do(http.MethodGet, "/login", nil, "192.168.1.10:1"); rec.Code != http.StatusOK {
		t.Errorf("réseau local : attendu 200, reçu %d", rec.Code)
	}
}

func TestParseGateways(t *testing.T) {
	table := "Iface\tDestination\tGateway \tFlags\tRefCnt\tUse\tMetric\tMask\n" +
		"eth0\t00000000\t010012AC\t0003\t0\t0\t0\t00000000\n" +
		"eth0\t000012AC\t00000000\t0001\t0\t0\t0\t0000FFFF\n"
	got := parseGateways(table)
	if len(got) != 1 || !got[0].Equal(net.ParseIP("172.18.0.1")) {
		t.Fatalf("passerelle attendue 172.18.0.1, obtenu %v", got)
	}
}

func TestAdminLoginLimitPerAddress(t *testing.T) {
	a, _, c := newTestAdmin(t)
	a.ipRate, a.ipBurst = rate.Every(time.Minute), 3
	for i := 0; i < 3; i++ {
		c.do(http.MethodPost, "/login", url.Values{"password": {"essai"}}, "192.168.1.66:1")
	}
	if rec := c.do(http.MethodPost, "/login", url.Values{"password": {"essai"}}, "192.168.1.66:1"); rec.Code != http.StatusTooManyRequests {
		t.Fatalf("adresse insistante : attendu 429, reçu %d", rec.Code)
	}
	// Le propriétaire, depuis un autre appareil, peut toujours se connecter.
	if rec := c.do(http.MethodPost, "/login", url.Values{"password": {a.initialPassword()}}, "192.168.1.10:1"); rec.Code != http.StatusSeeOther {
		t.Fatalf("autre adresse : attendu une connexion (303), reçu %d", rec.Code)
	}
}

func TestAdminRequiresInitialPasswordChange(t *testing.T) {
	a, _, c := newTestAdmin(t)
	a.requireChange = true
	c.login(a.initialPassword())
	if rec := c.get("/"); rec.Code != http.StatusSeeOther || rec.Header().Get("Location") != "/password" {
		t.Fatalf("mot de passe initial : attendu une redirection vers /password, reçu %d %q", rec.Code, rec.Header().Get("Location"))
	}
	if rec := c.get("/enrollment.png"); rec.Code != http.StatusSeeOther {
		t.Fatalf("QR d'enrôlement avant changement : attendu une redirection, reçu %d", rec.Code)
	}
	if rec := c.get("/password"); rec.Code != http.StatusOK {
		t.Fatalf("page du mot de passe : attendu 200, reçu %d", rec.Code)
	}
}
