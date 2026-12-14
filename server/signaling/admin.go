package main

import (
	"context"
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/sha256"
	"crypto/subtle"
	"crypto/tls"
	"crypto/x509"
	"crypto/x509/pkix"
	"embed"
	"encoding/csv"
	"encoding/pem"
	"errors"
	"fmt"
	"html/template"
	"log/slog"
	"math/big"
	"net"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"sync"
	"time"

	"golang.org/x/crypto/acme/autocert"
	"golang.org/x/crypto/bcrypt"
	"golang.org/x/time/rate"
	"rsc.io/qr"
)

//go:embed admin/*.html admin/style.css
var adminFiles embed.FS

// adminBcryptCost : coût du hachage du mot de passe (abaissé dans les tests).
var adminBcryptCost = 12

const (
	minAdminPassword = 12
	sessionCookie    = "__Host-babyphone_admin"
	sessionLifetime  = 12 * time.Hour
)

// Runtime regroupe ce que l'administration affiche et pilote.
type Runtime struct {
	cfg     Config
	started time.Time
	public  *publicAddress
	certs   *autocert.Manager
	relay   *relayGenerator
	hub     *Hub
	store   *Store
	enroll  *Enrollment
	events  *EventLog
	stats   *Stats        // facultatif
	updates *updateStatus // facultatif (UPDATE_CHECK=false)
}

// Admin est l'interface d'administration du NAS.
//
// Garde-fous : réseau local uniquement (adresse source privée), HTTPS avec un certificat auto-signé dont
// l'empreinte est affichée dans le journal, mot de passe haché (bcrypt), sessions de 12 h en cookie
// __Host- (Secure, HttpOnly, SameSite=Strict), jeton anti-CSRF sur chaque action, tentatives limitées,
// aucune ligne de JavaScript (politique CSP stricte).
type Admin struct {
	rt          *Runtime
	log         *slog.Logger
	cert        tls.Certificate
	fingerprint string
	logins      *rate.Limiter
	pages       map[string]*template.Template
	// lookupIP et probe : résolution DNS et appel HTTPS de la page Diagnostic (remplacés dans les tests).
	lookupIP func(ctx context.Context, host string) ([]net.IP, error)
	probe    func(ctx context.Context, url string) error

	mu       sync.Mutex
	hash     []byte
	initial  string
	sessions map[string]*adminSession

	// perIP limite les essais de mot de passe par adresse (logins reste la limite globale, plus large) :
	// un appareil du Wi-Fi ne peut plus empêcher le propriétaire de se connecter.
	perIP   map[string]*ipLimit
	ipRate  rate.Limit
	ipBurst int

	// gateways : adresses par lesquelles Docker relaie des connexions dont il masque l'origine
	// (proxy de ports en IPv6, passerelle du réseau du conteneur). Refusées par lanOnly.
	gateways []net.IP

	// requireChange impose de remplacer le mot de passe initial avant toute autre page.
	requireChange bool
}

type ipLimit struct {
	limiter *rate.Limiter
	seen    time.Time
}

type adminSession struct {
	expires time.Time
	csrf    string
}

func newAdmin(rt *Runtime, log *slog.Logger) (*Admin, error) {
	a := &Admin{
		rt: rt, log: log, logins: rate.NewLimiter(rate.Every(2*time.Second), 20), sessions: map[string]*adminSession{},
		perIP: map[string]*ipLimit{}, ipRate: rate.Every(6 * time.Second), ipBurst: 5,
		gateways: defaultGateways(), requireChange: true,
		lookupIP: defaultLookupIP, probe: defaultProbe,
	}
	var err error
	if a.cert, a.fingerprint, err = loadOrCreateAdminCert(rt.cfg.DataDir); err != nil {
		return nil, fmt.Errorf("certificat de l'administration : %w", err)
	}
	if err := a.loadPassword(); err != nil {
		return nil, fmt.Errorf("mot de passe de l'administration : %w", err)
	}
	a.pages = map[string]*template.Template{}
	funcs := template.FuncMap{"short": shortID, "when": frenchTime, "day": frenchDay}
	for _, page := range []string{"login", "dashboard", "password", "diagnostic"} {
		t, err := template.New("layout.html").Funcs(funcs).ParseFS(adminFiles, "admin/layout.html", "admin/"+page+".html")
		if err != nil {
			return nil, err
		}
		a.pages[page] = t
	}
	return a, nil
}

func (a *Admin) server() *http.Server {
	return &http.Server{
		Addr:              a.rt.cfg.AdminAddr,
		Handler:           a.routes(),
		TLSConfig:         &tls.Config{Certificates: []tls.Certificate{a.cert}, MinVersion: tls.VersionTLS12},
		ReadHeaderTimeout: 5 * time.Second,
		MaxHeaderBytes:    16 << 10,
	}
}

// initialPassword renvoie le mot de passe généré au premier lancement, tant qu'il n'a pas été changé.
func (a *Admin) initialPassword() string {
	a.mu.Lock()
	defer a.mu.Unlock()
	return a.initial
}

func (a *Admin) routes() http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /style.css", func(w http.ResponseWriter, _ *http.Request) {
		data, _ := adminFiles.ReadFile("admin/style.css")
		w.Header().Set("Content-Type", "text/css; charset=utf-8")
		_, _ = w.Write(data)
	})
	mux.HandleFunc("GET /login", a.loginPage)
	mux.HandleFunc("POST /login", a.login)
	mux.HandleFunc("POST /logout", a.authed(a.logout))
	mux.HandleFunc("GET /{$}", a.authed(a.dashboard))
	mux.HandleFunc("GET /diagnostic", a.authed(a.diagnosticPage))
	mux.HandleFunc("GET /events.csv", a.authed(a.eventsCSV))
	mux.HandleFunc("GET /enrollment.png", a.authed(a.enrollmentQR))
	mux.HandleFunc("POST /enrollment", a.authed(a.enrollmentAction))
	mux.HandleFunc("POST /device", a.authed(a.deviceAction))
	mux.HandleFunc("POST /family/delete", a.authed(a.deleteFamily))
	mux.HandleFunc("GET /password", a.authed(a.passwordPage))
	mux.HandleFunc("POST /password", a.authed(a.changePassword))
	return a.lanOnly(adminHeaders(mux))
}

// --- Garde-fous ---

// lanOnly refuse toute requête qui ne vient pas du réseau local, même si le port était redirigé par erreur sur la box.
//
// L'adresse source ne suffit pas : une connexion relayée par un proxy (Nginx Proxy Manager…) ou par le proxy de
// ports de Docker (port publié en IPv6) arrive avec une adresse privée, celle du proxy, quelle que soit son origine.
// On refuse donc aussi les requêtes qui portent un en-tête de proxy, et celles qui viennent de la passerelle Docker.
func (a *Admin) lanOnly(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		host, _, err := net.SplitHostPort(r.RemoteAddr)
		ip := net.ParseIP(host)
		if err != nil || ip == nil || !(ip.IsPrivate() || ip.IsLoopback() || ip.IsLinkLocalUnicast()) {
			http.Error(w, "Administration réservée au réseau local", http.StatusForbidden)
			return
		}
		for _, h := range []string{"X-Forwarded-For", "X-Real-Ip", "Forwarded"} {
			if r.Header.Get(h) != "" {
				http.Error(w, "Administration : connexion directe uniquement, sans proxy", http.StatusForbidden)
				return
			}
		}
		for _, gw := range a.gateways {
			if gw.Equal(ip) {
				http.Error(w, "Administration : origine masquée par Docker. Ouvrez https://<adresse IP du NAS>:8081 depuis le Wi-Fi de la maison", http.StatusForbidden)
				return
			}
		}
		next.ServeHTTP(w, r)
	})
}

// defaultGateways lit la passerelle par défaut du conteneur (/proc/net/route) : sous Docker, c'est l'adresse
// que prennent les connexions relayées par le proxy de ports. Hors Linux ou en cas d'erreur : aucune.
func defaultGateways() []net.IP {
	data, err := os.ReadFile("/proc/net/route")
	if err != nil {
		return nil
	}
	return parseGateways(string(data))
}

func parseGateways(table string) []net.IP {
	var out []net.IP
	for _, line := range strings.Split(table, "\n")[1:] {
		f := strings.Fields(line)
		if len(f) < 3 || f[1] != "00000000" {
			continue
		}
		v, err := strconv.ParseUint(f[2], 16, 32)
		if err != nil || v == 0 {
			continue
		}
		// Valeur en ordre little-endian (octets de poids faible en premier).
		out = append(out, net.IPv4(byte(v), byte(v>>8), byte(v>>16), byte(v>>24)))
	}
	return out
}

// allowLogin : limite par adresse (5 essais, puis un toutes les 6 s), puis limite globale plus large.
func (a *Admin) allowLogin(r *http.Request) bool {
	host, _, err := net.SplitHostPort(r.RemoteAddr)
	if err != nil {
		host = r.RemoteAddr
	}
	now := time.Now()
	a.mu.Lock()
	if len(a.perIP) > 256 {
		for k, v := range a.perIP {
			if now.Sub(v.seen) > 10*time.Minute {
				delete(a.perIP, k)
			}
		}
	}
	l, ok := a.perIP[host]
	if !ok {
		l = &ipLimit{limiter: rate.NewLimiter(a.ipRate, a.ipBurst)}
		a.perIP[host] = l
	}
	l.seen = now
	a.mu.Unlock()
	return l.limiter.Allow() && a.logins.Allow()
}

func adminHeaders(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		h := w.Header()
		h.Set("Content-Security-Policy", "default-src 'none'; style-src 'self'; img-src 'self'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'")
		h.Set("X-Frame-Options", "DENY")
		h.Set("X-Content-Type-Options", "nosniff")
		h.Set("Referrer-Policy", "no-referrer")
		h.Set("Cache-Control", "no-store")
		h.Set("Strict-Transport-Security", "max-age=31536000")
		next.ServeHTTP(w, r)
	})
}

type authedHandler func(http.ResponseWriter, *http.Request, *adminSession)

// authed exige une session valide ; pour une action (POST), il vérifie aussi le jeton anti-CSRF.
func (a *Admin) authed(next authedHandler) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		s := a.session(r)
		if s == nil {
			if r.Method == http.MethodGet {
				http.Redirect(w, r, "/login", http.StatusSeeOther)
			} else {
				http.Error(w, "Session expirée : reconnectez-vous", http.StatusUnauthorized)
			}
			return
		}
		if r.Method == http.MethodPost {
			r.Body = http.MaxBytesReader(w, r.Body, 8<<10)
			if subtle.ConstantTimeCompare([]byte(r.PostFormValue("csrf")), []byte(s.csrf)) != 1 {
				http.Error(w, "Jeton de sécurité invalide : rechargez la page", http.StatusForbidden)
				return
			}
		}
		// Le mot de passe initial a été écrit dans le journal Docker : il doit être remplacé avant tout le reste.
		if a.requireChange && a.initialPassword() != "" && r.URL.Path != "/password" && r.URL.Path != "/logout" {
			if r.Method == http.MethodGet {
				http.Redirect(w, r, "/password", http.StatusSeeOther)
			} else {
				http.Error(w, "Remplacez d'abord le mot de passe initial", http.StatusForbidden)
			}
			return
		}
		next(w, r, s)
	}
}

func (a *Admin) session(r *http.Request) *adminSession {
	c, err := r.Cookie(sessionCookie)
	if err != nil {
		return nil
	}
	a.mu.Lock()
	defer a.mu.Unlock()
	s := a.sessions[c.Value]
	if s == nil || time.Now().After(s.expires) {
		delete(a.sessions, c.Value)
		return nil
	}
	return s
}

// --- Connexion ---

func (a *Admin) loginPage(w http.ResponseWriter, r *http.Request) {
	if a.session(r) != nil {
		http.Redirect(w, r, "/", http.StatusSeeOther)
		return
	}
	a.render(w, "login", map[string]any{"Fingerprint": a.fingerprint})
}

func (a *Admin) login(w http.ResponseWriter, r *http.Request) {
	r.Body = http.MaxBytesReader(w, r.Body, 4<<10)
	if !a.allowLogin(r) {
		w.WriteHeader(http.StatusTooManyRequests)
		a.render(w, "login", map[string]any{"Error": "Trop de tentatives : réessayez dans une minute.", "Fingerprint": a.fingerprint})
		return
	}
	a.mu.Lock()
	hash := a.hash
	a.mu.Unlock()
	if bcrypt.CompareHashAndPassword(hash, []byte(r.PostFormValue("password"))) != nil {
		a.rt.events.Add(eventAdmin, "", "", "mot de passe refusé")
		w.WriteHeader(http.StatusUnauthorized)
		a.render(w, "login", map[string]any{"Error": "Mot de passe incorrect.", "Fingerprint": a.fingerprint})
		return
	}
	id := b64.EncodeToString(randomBytes(32))
	a.mu.Lock()
	for k, s := range a.sessions { // ménage des sessions expirées
		if time.Now().After(s.expires) {
			delete(a.sessions, k)
		}
	}
	a.sessions[id] = &adminSession{expires: time.Now().Add(sessionLifetime), csrf: b64.EncodeToString(randomBytes(32))}
	a.mu.Unlock()
	http.SetCookie(w, &http.Cookie{
		Name: sessionCookie, Value: id, Path: "/", MaxAge: int(sessionLifetime.Seconds()),
		Secure: true, HttpOnly: true, SameSite: http.SameSiteStrictMode,
	})
	a.rt.events.Add(eventAdmin, "", "", "connexion à l'administration")
	http.Redirect(w, r, "/", http.StatusSeeOther)
}

func (a *Admin) logout(w http.ResponseWriter, r *http.Request, _ *adminSession) {
	if c, err := r.Cookie(sessionCookie); err == nil {
		a.mu.Lock()
		delete(a.sessions, c.Value)
		a.mu.Unlock()
	}
	http.SetCookie(w, &http.Cookie{Name: sessionCookie, Value: "", Path: "/", MaxAge: -1, Secure: true, HttpOnly: true, SameSite: http.SameSiteStrictMode})
	http.Redirect(w, r, "/login", http.StatusSeeOther)
}

// --- Tableau de bord ---

var adminMessages = map[string]string{
	"code":         "Nouveau code d'enrôlement créé. L'ancien ne fonctionne plus ; les familles existantes ne sont pas touchées.",
	"open":         "Enrôlement ouvert.",
	"close":        "Enrôlement fermé : aucun nouveau téléphone bébé ne peut créer de famille.",
	"fixed":        "Ce code est imposé par la variable ENROLLMENT_TOKEN : modifiez-la puis redémarrez le conteneur.",
	"blocked":      "Appareil bloqué et déconnecté. Le téléphone bébé ne peut pas le réautoriser.",
	"unblocked":    "Appareil débloqué.",
	"disconnected": "Appareil déconnecté : il se reconnectera tout seul s'il est autorisé.",
	"deleted":      "Famille supprimée. Son téléphone bébé devra ressaisir le code d'enrôlement.",
	"confirm":      "Cochez la case de confirmation pour supprimer la famille.",
	"password":     "Mot de passe modifié.",
	"error":        "Action impossible.",
}

type deviceRow struct {
	ID, Name               string
	Owner, Blocked, Online bool
	Since, LastSeen        time.Time
	Version                string
}

type familyRow struct {
	ID      string
	Title   string
	Online  int
	Devices []deviceRow
}

func (a *Admin) dashboard(w http.ResponseWriter, r *http.Request, s *adminSession) {
	rt := a.rt
	code, open, fixed := rt.enroll.Snapshot()
	data := map[string]any{
		"CSRF":        s.csrf,
		"Msg":         adminMessages[r.URL.Query().Get("msg")],
		"Version":     version,
		"Uptime":      frenchDuration(time.Since(rt.started)),
		"Domain":      rt.cfg.Domain,
		"Proxy":       rt.cfg.ReverseProxy,
		"Connections": rt.hub.Connections(),
		"Code":        code,
		"Open":        open,
		"Fixed":       fixed,
		"Fingerprint": a.fingerprint,
		"Initial":     a.initialPassword() != "",
		"Stats":       rt.stats.Last(7),
		"Kinds":       eventKinds,
		"ReleasesURL": releasesPage,
	}
	if latest, _, _ := rt.updates.get(); updateAvailable(version, latest) {
		data["Update"] = latest
	}
	if rt.cfg.Domain != "" {
		ctx, cancel := context.WithTimeout(r.Context(), 2*time.Second)
		expiry := certificateExpiry(ctx, rt.certs, rt.cfg.Domain) // zéro derrière un proxy inverse
		cancel()
		data["CertExpiry"] = expiry
		data["CertOK"] = !expiry.IsZero() && time.Until(expiry) > 7*24*time.Hour
		source, checked, lastErr := rt.public.status()
		data["PublicIP"] = rt.public.get()
		data["PublicSource"] = source
		data["PublicChecked"] = checked
		data["PublicErr"] = lastErr
	}
	if rt.relay != nil {
		data["Relay"] = map[string]any{
			"Active": rt.relay.Active(), "Max": maxAllocations,
			"Port":  strings.TrimPrefix(rt.cfg.TURNListen, ":"),
			"Ports": fmt.Sprintf("%d-%d", rt.cfg.RelayMinPort, rt.cfg.RelayMaxPort),
		}
	}

	online := rt.hub.Online()
	var families []familyRow
	for _, f := range rt.store.Families() {
		row := familyRow{ID: f.ID, Title: "Famille " + shortID(f.ID)}
		for _, d := range f.Devices {
			since, isOnline := online[f.ID][d.ID]
			if d.Owner && d.Name != "" {
				row.Title = d.Name
			}
			if isOnline {
				row.Online++
			}
			row.Devices = append(row.Devices, deviceRow{
				ID: d.ID, Name: d.Name, Owner: d.Owner, Blocked: d.Blocked, Online: isOnline, Since: since,
				LastSeen: d.LastSeen, Version: d.Version,
			})
		}
		families = append(families, row)
	}
	data["Families"] = families

	kind := r.URL.Query().Get("kind")
	data["Kind"] = kind
	var events []eventRow
	for _, e := range rt.events.Recent() {
		if kind != "" && e.Kind != kind {
			continue
		}
		events = append(events, a.eventRow(e))
		if len(events) == 100 {
			break
		}
	}
	data["Events"] = events
	a.render(w, "dashboard", data)
}

type eventRow struct {
	At                   time.Time
	Kind, Family, Device string
	Detail               string
}

func (a *Admin) eventRow(e Event) eventRow {
	device := a.rt.store.Name(e.Family, e.Device)
	if device == "" {
		device = shortID(e.Device)
	}
	return eventRow{At: e.At, Kind: e.Kind, Family: shortID(e.Family), Device: device, Detail: e.Detail}
}

// eventsCSV télécharge tout le journal conservé (tableur). Aucune donnée sensible : connexions et actions.
func (a *Admin) eventsCSV(w http.ResponseWriter, _ *http.Request, _ *adminSession) {
	w.Header().Set("Content-Type", "text/csv; charset=utf-8")
	w.Header().Set("Content-Disposition", `attachment; filename="babyphone-journal.csv"`)
	_, _ = w.Write([]byte("\ufeff")) // BOM : accents corrects à l'ouverture dans Excel
	out := csv.NewWriter(w)
	out.Comma = ';'
	_ = out.Write([]string{"Date", "Événement", "Famille", "Appareil", "Détail"})
	for _, e := range a.rt.events.Recent() {
		row := a.eventRow(e)
		_ = out.Write([]string{e.At.Local().Format("2006-01-02 15:04:05"), csvSafe(row.Kind), csvSafe(e.Family), csvSafe(row.Device), csvSafe(row.Detail)})
	}
	out.Flush()
}

// csvSafe neutralise les formules : un nom d'appareil commençant par « = » ne doit pas s'exécuter dans un tableur.
func csvSafe(s string) string {
	if s != "" && strings.ContainsRune("=+-@\t\r", rune(s[0])) {
		return "'" + s
	}
	return s
}

func (a *Admin) diagnosticPage(w http.ResponseWriter, r *http.Request, s *adminSession) {
	a.render(w, "diagnostic", map[string]any{
		"CSRF":        s.csrf,
		"Fingerprint": a.fingerprint,
		"Checks":      a.diagnostics(r.Context()),
		"At":          time.Now(),
	})
}

// enrollmentURI est lu par le téléphone bébé (Réglages → Accès à distance → Scanner le QR code du NAS).
func enrollmentURI(domain, code string) string {
	q := url.Values{}
	q.Set("v", "1")
	q.Set("srv", domain)
	q.Set("code", code)
	return "babyphone://enroll?" + q.Encode()
}

func (a *Admin) enrollmentQR(w http.ResponseWriter, _ *http.Request, _ *adminSession) {
	code, open, _ := a.rt.enroll.Snapshot()
	if a.rt.cfg.Domain == "" || !open {
		http.NotFound(w, nil)
		return
	}
	c, err := qr.Encode(enrollmentURI(a.rt.cfg.Domain, code), qr.M)
	if err != nil {
		http.Error(w, "QR code impossible", http.StatusInternalServerError)
		return
	}
	c.Scale = 6
	w.Header().Set("Content-Type", "image/png")
	_, _ = w.Write(c.PNG())
}

func (a *Admin) enrollmentAction(w http.ResponseWriter, r *http.Request, _ *adminSession) {
	var err error
	msg := r.PostFormValue("action")
	switch msg {
	case "code":
		err = a.rt.enroll.Regenerate()
		if errors.Is(err, errEnrollmentFixed) {
			msg, err = "fixed", nil
		}
	case "open", "close":
		err = a.rt.enroll.SetOpen(msg == "open")
	default:
		msg = "error"
	}
	if err != nil {
		a.log.Error("administration : enrôlement", "error", err)
		msg = "error"
	} else if msg != "error" && msg != "fixed" {
		a.rt.events.Add(eventAdmin, "", "", map[string]string{"code": "nouveau code d'enrôlement", "open": "enrôlement ouvert", "close": "enrôlement fermé"}[msg])
	}
	http.Redirect(w, r, "/?msg="+msg, http.StatusSeeOther)
}

func (a *Admin) deviceAction(w http.ResponseWriter, r *http.Request, _ *adminSession) {
	family, device, action := r.PostFormValue("family"), r.PostFormValue("device"), r.PostFormValue("action")
	msg := "error"
	if validID(family) && validID(device) {
		var err error
		switch action {
		case "block", "unblock":
			err = a.rt.store.SetBlocked(family, device, action == "block")
			if err == nil {
				msg = action + "ed"
				if action == "block" {
					a.rt.hub.kick(family, device)
				}
			}
		case "disconnect":
			a.rt.hub.kick(family, device)
			msg = "disconnected"
		}
		if err != nil {
			a.log.Warn("administration : appareil", "error", err)
			msg = "error"
		}
		if msg != "error" {
			a.rt.events.Add(eventAdmin, family, device, map[string]string{"blocked": "appareil bloqué", "unblocked": "appareil débloqué", "disconnected": "appareil déconnecté"}[msg])
		}
	}
	http.Redirect(w, r, "/?msg="+msg, http.StatusSeeOther)
}

func (a *Admin) deleteFamily(w http.ResponseWriter, r *http.Request, _ *adminSession) {
	family := r.PostFormValue("family")
	if r.PostFormValue("confirm") != "on" {
		http.Redirect(w, r, "/?msg=confirm", http.StatusSeeOther)
		return
	}
	msg := "error"
	if validID(family) {
		if _, err := a.rt.store.DeleteFamily(family); err == nil {
			a.rt.hub.DisconnectFamily(family)
			a.rt.events.Add(eventAdmin, family, "", "famille supprimée")
			msg = "deleted"
		}
	}
	http.Redirect(w, r, "/?msg="+msg, http.StatusSeeOther)
}

// --- Mot de passe ---

func (a *Admin) passwordPage(w http.ResponseWriter, _ *http.Request, s *adminSession) {
	a.render(w, "password", map[string]any{"CSRF": s.csrf, "Min": minAdminPassword, "Initial": a.initialPassword() != ""})
}

func (a *Admin) changePassword(w http.ResponseWriter, r *http.Request, s *adminSession) {
	current, next, confirm := r.PostFormValue("current"), r.PostFormValue("new"), r.PostFormValue("confirm")
	fail := func(text string) {
		w.WriteHeader(http.StatusBadRequest)
		a.render(w, "password", map[string]any{"CSRF": s.csrf, "Min": minAdminPassword, "Error": text, "Initial": a.initialPassword() != ""})
	}
	a.mu.Lock()
	hash := a.hash
	a.mu.Unlock()
	switch {
	case !a.allowLogin(r):
		fail("Trop de tentatives : réessayez dans une minute.")
	case bcrypt.CompareHashAndPassword(hash, []byte(current)) != nil:
		fail("Mot de passe actuel incorrect.")
	case len([]rune(next)) < minAdminPassword:
		fail(fmt.Sprintf("Le nouveau mot de passe doit faire au moins %d caractères.", minAdminPassword))
	case len(next) > 72:
		fail("Le nouveau mot de passe ne doit pas dépasser 72 octets.")
	case next != confirm:
		fail("Les deux saisies du nouveau mot de passe diffèrent.")
	default:
		if err := a.setPassword(next); err != nil {
			a.log.Error("administration : mot de passe", "error", err)
			fail("Enregistrement impossible.")
			return
		}
		a.rt.events.Add(eventAdmin, "", "", "mot de passe modifié")
		http.Redirect(w, r, "/?msg=password", http.StatusSeeOther)
	}
}

func (a *Admin) passwordPaths() (hash, initial string) {
	return filepath.Join(a.rt.cfg.DataDir, "admin-password.hash"), filepath.Join(a.rt.cfg.DataDir, "admin-password-initial.txt")
}

// loadPassword : ADMIN_PASSWORD (s'il est fourni) remplace le mot de passe ; sinon on relit le hachage,
// ou on crée au premier lancement un mot de passe aléatoire affiché dans le journal jusqu'à ce qu'il soit changé.
func (a *Admin) loadPassword() error {
	hashPath, initialPath := a.passwordPaths()
	if a.rt.cfg.AdminPassword != "" {
		return a.setPassword(a.rt.cfg.AdminPassword)
	}
	if data, err := os.ReadFile(hashPath); err == nil {
		a.hash = []byte(strings.TrimSpace(string(data)))
		if initial, err := os.ReadFile(initialPath); err == nil {
			a.initial = strings.TrimSpace(string(initial))
		}
		return nil
	} else if !errors.Is(err, os.ErrNotExist) {
		return err
	}
	initial := newEnrollmentCode()[:23] // quatre groupes de cinq : environ 100 bits
	if err := os.WriteFile(initialPath, []byte(initial+"\n"), 0o600); err != nil {
		return err
	}
	a.initial = initial // avant setPassword, qui efface le fichier du mot de passe initial s'il change
	return a.setPassword(initial)
}

func (a *Admin) setPassword(password string) error {
	hash, err := bcrypt.GenerateFromPassword([]byte(password), adminBcryptCost)
	if err != nil {
		return err
	}
	hashPath, initialPath := a.passwordPaths()
	if err := os.WriteFile(hashPath+".tmp", hash, 0o600); err != nil {
		return err
	}
	if err := os.Rename(hashPath+".tmp", hashPath); err != nil {
		return err
	}
	a.mu.Lock()
	a.hash = hash
	if a.initial != password {
		a.initial = ""
		_ = os.Remove(initialPath)
	}
	a.sessions = map[string]*adminSession{} // un changement de mot de passe ferme les autres sessions
	a.mu.Unlock()
	return nil
}

// --- Affichage ---

func (a *Admin) render(w http.ResponseWriter, page string, data map[string]any) {
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	if err := a.pages[page].Execute(w, data); err != nil {
		a.log.Error("administration : affichage", "page", page, "error", err)
	}
}

func shortID(id string) string {
	if len(id) > 8 {
		return id[:8]
	}
	return id
}

var frenchMonths = [...]string{"janv.", "févr.", "mars", "avr.", "mai", "juin", "juil.", "août", "sept.", "oct.", "nov.", "déc."}

func frenchTime(t time.Time) string {
	if t.IsZero() {
		return "—"
	}
	t = t.Local()
	now := time.Now().Local()
	if t.Year() == now.Year() && t.YearDay() == now.YearDay() {
		return t.Format("15:04:05")
	}
	return fmt.Sprintf("%d %s %d, %s", t.Day(), frenchMonths[t.Month()-1], t.Year(), t.Format("15:04"))
}

var frenchWeekdays = [...]string{"dim.", "lun.", "mar.", "mer.", "jeu.", "ven.", "sam."}

// frenchDay transforme « 2026-12-12 » en « sam. 12 déc. ».
func frenchDay(day string) string {
	t, err := time.ParseInLocation("2006-01-02", day, time.Local)
	if err != nil {
		return day
	}
	return fmt.Sprintf("%s %d %s", frenchWeekdays[t.Weekday()], t.Day(), frenchMonths[t.Month()-1])
}

func frenchDuration(d time.Duration) string {
	d = d.Round(time.Minute)
	days := int(d.Hours()) / 24
	hours := int(d.Hours()) % 24
	minutes := int(d.Minutes()) % 60
	switch {
	case days > 0:
		return fmt.Sprintf("%d j %d h", days, hours)
	case hours > 0:
		return fmt.Sprintf("%d h %02d min", hours, minutes)
	default:
		return fmt.Sprintf("%d min", minutes)
	}
}

// loadOrCreateAdminCert crée au premier lancement un certificat auto-signé (ECDSA P-256, 10 ans)
// et renvoie son empreinte SHA-256, à comparer avec celle qu'affiche le navigateur.
func loadOrCreateAdminCert(dir string) (tls.Certificate, string, error) {
	certPath, keyPath := filepath.Join(dir, "admin-cert.pem"), filepath.Join(dir, "admin-key.pem")
	if cert, err := tls.LoadX509KeyPair(certPath, keyPath); err == nil {
		return cert, certFingerprint(cert.Certificate[0]), nil
	}
	key, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		return tls.Certificate{}, "", err
	}
	serial, err := rand.Int(rand.Reader, new(big.Int).Lsh(big.NewInt(1), 127))
	if err != nil {
		return tls.Certificate{}, "", err
	}
	template := &x509.Certificate{
		SerialNumber: serial,
		Subject:      pkix.Name{CommonName: "Babyphone administration", Organization: []string{"Babyphone"}},
		NotBefore:    time.Now().Add(-time.Hour),
		NotAfter:     time.Now().AddDate(10, 0, 0),
		KeyUsage:     x509.KeyUsageDigitalSignature,
		ExtKeyUsage:  []x509.ExtKeyUsage{x509.ExtKeyUsageServerAuth},
		DNSNames:     []string{"babyphone.local", "localhost"},
	}
	der, err := x509.CreateCertificate(rand.Reader, template, template, &key.PublicKey, key)
	if err != nil {
		return tls.Certificate{}, "", err
	}
	keyDER, err := x509.MarshalECPrivateKey(key)
	if err != nil {
		return tls.Certificate{}, "", err
	}
	if err := os.WriteFile(keyPath, pem.EncodeToMemory(&pem.Block{Type: "EC PRIVATE KEY", Bytes: keyDER}), 0o600); err != nil {
		return tls.Certificate{}, "", err
	}
	if err := os.WriteFile(certPath, pem.EncodeToMemory(&pem.Block{Type: "CERTIFICATE", Bytes: der}), 0o600); err != nil {
		return tls.Certificate{}, "", err
	}
	cert, err := tls.LoadX509KeyPair(certPath, keyPath)
	return cert, certFingerprint(der), err
}

func certFingerprint(der []byte) string {
	sum := sha256.Sum256(der)
	parts := make([]string, len(sum))
	for i, b := range sum {
		parts[i] = fmt.Sprintf("%02X", b)
	}
	return strings.Join(parts, ":")
}
