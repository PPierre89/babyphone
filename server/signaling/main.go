// Serveur de signalisation du babyphone.
//
// Il met en relation les téléphones d'une même famille et relaie leurs messages
// WebRTC (offres, réponses, candidats ICE) et leurs alertes. Il ne voit jamais
// l'audio ni la vidéo. Il ne conserve que les clés publiques des téléphones.
//
// Tout-en-un pour un NAS : certificat HTTPS automatique (Let's Encrypt), relais TURN
// intégré pour la 4G, mise à jour DuckDNS, secrets générés au premier lancement.
//
// Chaque appareil s'authentifie en signant un défi avec sa clé Keystore (ECDSA P-256).
// Le téléphone bébé enrôle sa famille une fois, avec le code d'enrôlement du NAS, puis
// déclare lui-même les téléphones parents qu'il a appairés par QR code.
// Le contenu des messages est scellé de bout en bout par les téléphones : le serveur
// ne voit que les types de messages et les identifiants d'appareils.
package main

import (
	"context"
	"errors"
	"flag"
	"fmt"
	"log/slog"
	"net"
	"net/http"
	"os"
	"os/signal"
	"regexp"
	"strconv"
	"strings"
	"syscall"
	"time"
	_ "time/tzdata" // fuseaux horaires embarqués : l'image distroless n'en a pas (variable TZ)

	"github.com/coder/websocket"
)

// version est injectée au build : go build -ldflags "-X main.version=1.2.3".
var version = "dev"

// Config regroupe tous les réglages. Seul DOMAIN est utile en pratique : le reste a des valeurs
// par défaut, et les secrets (code d'enrôlement, secret TURN) sont générés au premier lancement.
type Config struct {
	// ListenAddr : HTTP en clair, pour la sonde de santé ou un proxy inverse placé devant.
	ListenAddr string
	// Domain : nom public du NAS. S'il est renseigné, le serveur obtient lui-même son certificat
	// Let's Encrypt (défi TLS-ALPN, port 443 seulement) et sert en HTTPS sur HTTPSAddr.
	Domain    string
	HTTPSAddr string
	// ReverseProxy : un proxy inverse (Nginx Proxy Manager, Caddy…) occupe déjà le port 443 de la box et
	// fournit le certificat. Le serveur ne demande alors aucun certificat et sert les téléphones sur ListenAddr.
	ReverseProxy bool
	// UpdateCheck : vérifier une fois par jour s'il existe une version plus récente (UPDATE_CHECK=false pour couper).
	UpdateCheck bool
	ACMEEmail   string
	// DuckDNSToken : si le domaine est en .duckdns.org, le serveur met lui-même à jour son adresse.
	DuckDNSToken string
	// PublicIP : adresse annoncée par le relais TURN. Vide : déduite du domaine (ou de DuckDNS).
	PublicIP string
	DataDir  string
	// EnrollmentToken impose le code d'enrôlement ; vide : code généré et conservé (voir Enrollment).
	EnrollmentToken  string
	EnrollmentClosed bool
	// AdminAddr : interface d'administration (HTTPS auto-signé, réseau local uniquement) ; "" pour la couper.
	AdminAddr     string
	AdminPassword string
	TURNSecret    string
	TURNURLs      []string
	// TURNListen : adresse UDP du relais intégré ; vide s'il est désactivé ou externe (coturn).
	TURNListen   string
	RelayMinPort int
	RelayMaxPort int
	TURNTTL      time.Duration
	AuthTimeout  time.Duration
	Limits       Limits
}

var domainPattern = regexp.MustCompile(`^(?i)[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+$`)

// configFromEnv lit l'environnement, sans toucher au disque (voir prepareSecrets).
func configFromEnv() (Config, error) {
	cfg := Config{
		ListenAddr:      ":8080",
		HTTPSAddr:       ":8443",
		Domain:          strings.ToLower(strings.TrimSpace(firstEnv("DOMAIN", "SIGNALING_DOMAIN"))),
		ACMEEmail:       os.Getenv("ACME_EMAIL"),
		DuckDNSToken:    strings.TrimSpace(os.Getenv("DUCKDNS_TOKEN")),
		PublicIP:        strings.TrimSpace(os.Getenv("PUBLIC_IP")),
		DataDir:         "/data",
		AdminAddr:       ":8081",
		AdminPassword:   os.Getenv("ADMIN_PASSWORD"),
		EnrollmentToken: strings.TrimSpace(os.Getenv("ENROLLMENT_TOKEN")),
		TURNSecret:      os.Getenv("TURN_SECRET"),
		RelayMinPort:    49160,
		RelayMaxPort:    49200,
		TURNTTL:         24 * time.Hour,
		AuthTimeout:     10 * time.Second,
		Limits:          DefaultLimits(),
	}
	if v := os.Getenv("LISTEN_ADDR"); v != "" {
		cfg.ListenAddr = v
	}
	if v := os.Getenv("HTTPS_ADDR"); v != "" {
		cfg.HTTPSAddr = v
	}
	if v := os.Getenv("DATA_DIR"); v != "" {
		cfg.DataDir = v
	}
	if cfg.Domain != "" && !domainPattern.MatchString(cfg.Domain) {
		return cfg, fmt.Errorf("DOMAIN invalide : %q (attendu par exemple monbebe.duckdns.org, sans https:// ni wss://)", cfg.Domain)
	}
	if cfg.DuckDNSToken != "" && !strings.HasSuffix(cfg.Domain, ".duckdns.org") {
		return cfg, errors.New("DUCKDNS_TOKEN demande un DOMAIN en .duckdns.org")
	}
	if cfg.PublicIP != "" {
		if ip := net.ParseIP(cfg.PublicIP); ip == nil || ip.To4() == nil {
			return cfg, fmt.Errorf("PUBLIC_IP invalide : %q", cfg.PublicIP)
		}
	}
	if cfg.EnrollmentToken != "" && len(normalizeCode(cfg.EnrollmentToken)) < 16 {
		return cfg, errors.New("ENROLLMENT_TOKEN doit faire au moins 16 caractères (ou laissez-le vide : un code est généré)")
	}
	cfg.EnrollmentClosed, _ = strconv.ParseBool(os.Getenv("ENROLLMENT_CLOSED"))
	cfg.ReverseProxy, _ = strconv.ParseBool(os.Getenv("REVERSE_PROXY"))
	cfg.UpdateCheck = true
	if v, err := strconv.ParseBool(os.Getenv("UPDATE_CHECK")); err == nil {
		cfg.UpdateCheck = v
	}
	if v, ok := os.LookupEnv("ADMIN_ADDR"); ok {
		cfg.AdminAddr = v
		if off, _ := strconv.ParseBool(os.Getenv("ADMIN_DISABLED")); off || v == "off" {
			cfg.AdminAddr = ""
		}
	} else if off, _ := strconv.ParseBool(os.Getenv("ADMIN_DISABLED")); off {
		cfg.AdminAddr = ""
	}
	if cfg.AdminPassword != "" && len(cfg.AdminPassword) < minAdminPassword {
		return cfg, fmt.Errorf("ADMIN_PASSWORD doit faire au moins %d caractères", minAdminPassword)
	}
	if v := os.Getenv("RELAY_PORTS"); v != "" {
		min, max, ok := strings.Cut(v, "-")
		lo, err1 := strconv.Atoi(min)
		hi, err2 := strconv.Atoi(max)
		if !ok || err1 != nil || err2 != nil || lo < 1024 || hi > 65535 || hi < lo {
			return cfg, fmt.Errorf("RELAY_PORTS invalide : %q (attendu par exemple 49160-49200)", v)
		}
		cfg.RelayMinPort, cfg.RelayMaxPort = lo, hi
	}

	// Relais TURN : externe (TURN_URLS, ex. coturn), intégré (par défaut avec un domaine), ou aucun.
	for _, u := range strings.Split(os.Getenv("TURN_URLS"), ",") {
		u = strings.TrimSpace(u)
		if u == "" {
			continue
		}
		if !strings.HasPrefix(u, "stun:") && !strings.HasPrefix(u, "turn:") && !strings.HasPrefix(u, "turns:") {
			return cfg, fmt.Errorf("adresse invalide dans TURN_URLS : %q", u)
		}
		cfg.TURNURLs = append(cfg.TURNURLs, u)
	}
	if len(cfg.TURNURLs) > 0 && cfg.TURNSecret == "" {
		return cfg, errors.New("TURN_SECRET est obligatoire quand TURN_URLS est renseigné")
	}
	if off, _ := strconv.ParseBool(os.Getenv("TURN_DISABLED")); len(cfg.TURNURLs) == 0 && cfg.Domain != "" && !off {
		port := 3478
		if v := os.Getenv("TURN_PORT"); v != "" {
			p, err := strconv.Atoi(v)
			if err != nil || p < 1 || p > 65535 {
				return cfg, fmt.Errorf("TURN_PORT invalide : %q", v)
			}
			port = p
		}
		cfg.TURNListen = fmt.Sprintf(":%d", port)
		cfg.TURNURLs = []string{
			fmt.Sprintf("stun:%s:%d", cfg.Domain, port),
			fmt.Sprintf("turn:%s:%d?transport=udp", cfg.Domain, port),
		}
	}
	return cfg, nil
}

func firstEnv(names ...string) string {
	for _, n := range names {
		if v := os.Getenv(n); v != "" {
			return v
		}
	}
	return ""
}

// httpsMode décrit qui fournit le HTTPS des téléphones, pour le journal.
func httpsMode(cfg Config) string {
	switch {
	case cfg.Domain == "":
		return "aucun"
	case cfg.ReverseProxy:
		return "proxy inverse"
	default:
		return "Let's Encrypt intégré"
	}
}

func NewHandler(cfg Config, hub *Hub) http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /healthz", func(w http.ResponseWriter, _ *http.Request) {
		w.Header().Set("Content-Type", "text/plain")
		_, _ = w.Write([]byte("ok"))
	})
	mux.HandleFunc("GET /ws", func(w http.ResponseWriter, r *http.Request) {
		family := r.URL.Query().Get("family")
		device := r.URL.Query().Get("device")
		if !validID(family) || !validID(device) {
			http.Error(w, "identifiants invalides", http.StatusBadRequest)
			return
		}
		// Les clients sont des applications Android, pas des navigateurs : pas d'en-tête Origin
		// attendu. Une requête qui en porte un vient d'une page web et est refusée.
		if r.Header.Get("Origin") != "" {
			http.Error(w, "origine refusée", http.StatusForbidden)
			return
		}
		conn, err := websocket.Accept(w, r, &websocket.AcceptOptions{InsecureSkipVerify: true})
		if err != nil {
			return
		}
		hub.serve(r.Context(), conn, family, device)
	})
	return securityHeaders(mux)
}

func securityHeaders(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("X-Content-Type-Options", "nosniff")
		w.Header().Set("Cache-Control", "no-store")
		next.ServeHTTP(w, r)
	})
}

func healthcheck(addr string) int {
	host := addr
	if strings.HasPrefix(host, ":") {
		host = "127.0.0.1" + host
	}
	client := http.Client{Timeout: 2 * time.Second}
	resp, err := client.Get("http://" + host + "/healthz")
	if err != nil || resp.StatusCode != http.StatusOK {
		return 1
	}
	return 0
}

func main() {
	check := flag.Bool("healthcheck", false, "vérifie que le serveur local répond (pour Docker)")
	showVersion := flag.Bool("version", false, "affiche la version et quitte")
	flag.Parse()
	if *showVersion {
		fmt.Println(version)
		return
	}

	log := slog.New(slog.NewJSONHandler(os.Stdout, nil))
	if *check {
		addr := os.Getenv("LISTEN_ADDR")
		if addr == "" {
			addr = ":8080"
		}
		os.Exit(healthcheck(addr))
	}

	cfg, err := configFromEnv()
	if err != nil {
		log.Error("configuration invalide", "error", err)
		os.Exit(1)
	}
	if err := prepareSecrets(&cfg); err != nil {
		log.Error("secrets illisibles ou impossibles à créer", "error", err, "dossier", cfg.DataDir)
		os.Exit(1)
	}

	store, err := OpenStore(cfg.DataDir)
	if err != nil {
		log.Error("lecture des familles impossible", "error", err)
		os.Exit(1)
	}
	enroll, err := NewEnrollment(cfg.DataDir, cfg.EnrollmentToken, cfg.EnrollmentClosed)
	if err != nil {
		log.Error("code d'enrôlement illisible", "error", err)
		os.Exit(1)
	}
	events, err := OpenEventLog(cfg.DataDir, 1000)
	if err != nil {
		log.Warn("journal précédent illisible, il repart de zéro", "error", err)
		events = NewEventLog(1000)
	}
	stats, err := OpenStats(cfg.DataDir)
	if err != nil {
		log.Warn("statistiques illisibles, elles repartent de zéro", "error", err)
		stats, _ = OpenStats("")
	}

	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()

	hub := NewHub(cfg, store, enroll, events, log)
	hub.stats = stats
	handler := NewHandler(cfg, hub)
	servers := []*http.Server{{
		Addr:              cfg.ListenAddr,
		Handler:           handler,
		ReadHeaderTimeout: 5 * time.Second,
		MaxHeaderBytes:    8 << 10,
	}}

	rt := &Runtime{cfg: cfg, started: time.Now(), public: &publicAddress{}, hub: hub, store: store, enroll: enroll, events: events, stats: stats}
	go persistPeriodically(ctx, stats, store)
	if cfg.UpdateCheck {
		rt.updates = &updateStatus{}
		go watchUpdates(ctx, rt.updates, log)
	}
	if cfg.Domain != "" {
		go watchPublicAddress(ctx, cfg, rt.public, log)
		if !cfg.ReverseProxy {
			https, manager := httpsServer(cfg, handler)
			rt.certs = manager
			servers = append(servers, https)
			go warmCertificate(ctx, cfg, manager, log)
		}
	}
	if cfg.TURNListen != "" {
		relay, generator, err := startTURN(cfg, rt.public, log, func() {
			stats.Add(statRelay)
			events.Add(eventRelay, "", "", "session ouverte")
		})
		if err != nil {
			log.Error("relais TURN impossible à démarrer", "error", err, "addr", cfg.TURNListen)
			os.Exit(1)
		}
		rt.relay = generator
		defer relay.Close()
	}
	code, open, _ := enroll.Snapshot()
	banner := bannerInfo{Code: code, Open: open}
	if cfg.AdminAddr != "" {
		admin, err := newAdmin(rt, log)
		if err != nil {
			log.Error("administration impossible à démarrer", "error", err)
			os.Exit(1)
		}
		servers = append(servers, admin.server())
		banner.AdminAddr, banner.AdminPassword, banner.AdminFingerprint = cfg.AdminAddr, admin.initialPassword(), admin.fingerprint
	}

	go func() {
		<-ctx.Done()
		shutdown, cancel := context.WithTimeout(context.Background(), 10*time.Second)
		defer cancel()
		for _, srv := range servers {
			_ = srv.Shutdown(shutdown)
		}
	}()

	log.Info("serveur démarré", "version", version, "http", cfg.ListenAddr, "domaine", cfg.Domain,
		"https", httpsMode(cfg), "turn_integre", cfg.TURNListen != "", "enrolement", open, "administration", cfg.AdminAddr)
	printBanner(os.Stdout, cfg, banner)

	errs := make(chan error, len(servers))
	for _, srv := range servers {
		go func(srv *http.Server) {
			var err error
			if srv.TLSConfig != nil {
				err = srv.ListenAndServeTLS("", "")
			} else {
				err = srv.ListenAndServe()
			}
			if errors.Is(err, http.ErrServerClosed) {
				err = nil
			}
			errs <- err
		}(srv)
	}
	for range servers {
		if err := <-errs; err != nil {
			_ = stats.Flush()
			_ = store.Flush()
			log.Error("arrêt sur erreur", "error", err)
			os.Exit(1)
		}
	}
	_ = stats.Flush()
	_ = store.Flush()
}
