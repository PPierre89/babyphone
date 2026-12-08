// Serveur de signalisation du babyphone.
//
// Il met en relation les téléphones d'une même famille et relaie leurs messages
// WebRTC (offres, réponses, candidats ICE) et leurs alertes. Il ne voit jamais
// l'audio ni la vidéo, et ne stocke rien sur disque.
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
	"net/http"
	"os"
	"os/signal"
	"strings"
	"syscall"
	"time"

	"github.com/coder/websocket"
)

// version est injectée au build : go build -ldflags "-X main.version=1.2.3".
var version = "dev"

type Config struct {
	ListenAddr string
	DataDir    string
	// EnrollmentToken permet à un téléphone bébé de créer sa famille. Vide : enrôlement fermé.
	EnrollmentToken string
	TURNSecret      string
	TURNURLs        []string
	TURNTTL         time.Duration
	AuthTimeout     time.Duration
	Limits          Limits
}

func configFromEnv() (Config, error) {
	cfg := Config{
		ListenAddr:      ":8080",
		DataDir:         "/data",
		EnrollmentToken: os.Getenv("ENROLLMENT_TOKEN"),
		TURNSecret:      os.Getenv("TURN_SECRET"),
		TURNTTL:         24 * time.Hour,
		AuthTimeout:     10 * time.Second,
		Limits:          DefaultLimits(),
	}
	if v := os.Getenv("LISTEN_ADDR"); v != "" {
		cfg.ListenAddr = v
	}
	if v := os.Getenv("DATA_DIR"); v != "" {
		cfg.DataDir = v
	}
	if cfg.EnrollmentToken != "" && len(cfg.EnrollmentToken) < 16 {
		return cfg, errors.New("ENROLLMENT_TOKEN doit faire au moins 16 caractères (openssl rand -base64 24)")
	}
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
	return cfg, nil
}

// NewHandler expose /healthz et /ws.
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

	store, err := OpenStore(cfg.DataDir)
	if err != nil {
		log.Error("lecture des familles impossible", "error", err)
		os.Exit(1)
	}

	srv := &http.Server{
		Addr:              cfg.ListenAddr,
		Handler:           NewHandler(cfg, NewHub(cfg, store, log)),
		ReadHeaderTimeout: 5 * time.Second,
		MaxHeaderBytes:    8 << 10,
	}

	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()
	go func() {
		<-ctx.Done()
		shutdown, cancel := context.WithTimeout(context.Background(), 10*time.Second)
		defer cancel()
		_ = srv.Shutdown(shutdown)
	}()

	log.Info("serveur de signalisation démarré", "version", version, "addr", cfg.ListenAddr,
		"enrolement", cfg.EnrollmentToken != "", "turn", len(cfg.TURNURLs) > 0)
	if err := srv.ListenAndServe(); err != nil && !errors.Is(err, http.ErrServerClosed) {
		log.Error("arrêt sur erreur", "error", err)
		os.Exit(1)
	}
}
