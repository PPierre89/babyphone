package main

import (
	"context"
	"crypto/tls"
	"crypto/x509"
	"encoding/pem"
	"io"
	"log/slog"
	"net"
	"net/http"
	"net/url"
	"path/filepath"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"golang.org/x/crypto/acme/autocert"
)

// httpsServer sert le même gestionnaire en HTTPS avec un certificat Let's Encrypt obtenu et renouvelé
// automatiquement. Défi TLS-ALPN-01 : seul le port 443 doit être ouvert sur la box (pas le port 80).
func httpsServer(cfg Config, handler http.Handler) (*http.Server, *autocert.Manager) {
	manager := &autocert.Manager{
		Prompt:     autocert.AcceptTOS,
		HostPolicy: autocert.HostWhitelist(cfg.Domain),
		Cache:      autocert.DirCache(filepath.Join(cfg.DataDir, "certs")),
		Email:      cfg.ACMEEmail,
	}
	tlsConfig := manager.TLSConfig()
	// TLS 1.2 minimum : Android 8 et 9 (téléphones bébé recyclés) ne parlent pas TLS 1.3.
	// Les suites par défaut de Go en TLS 1.2 sont toutes à confidentialité persistante et AEAD.
	tlsConfig.MinVersion = tls.VersionTLS12
	return &http.Server{
		Addr:              cfg.HTTPSAddr,
		Handler:           handler,
		TLSConfig:         tlsConfig,
		ReadHeaderTimeout: 5 * time.Second,
		MaxHeaderBytes:    8 << 10,
	}, manager
}

// warmCertificate demande le certificat dès le démarrage, pour que le journal dise tout de suite si la box
// redirige bien le port 443 (sinon, la première connexion d'un téléphone échouerait sans explication).
func warmCertificate(ctx context.Context, cfg Config, manager *autocert.Manager, log *slog.Logger) {
	select {
	case <-ctx.Done():
		return
	case <-time.After(3 * time.Second): // laisse le serveur HTTPS démarrer : le défi arrive sur lui
	}
	for attempt := 1; ; attempt++ {
		_, err := manager.GetCertificate(&tls.ClientHelloInfo{ServerName: cfg.Domain})
		if err == nil {
			log.Info("certificat HTTPS prêt", "domaine", cfg.Domain)
			return
		}
		log.Warn("certificat HTTPS pas encore obtenu : vérifiez que le domaine pointe vers la box et que le port 443 de la box est redirigé vers le port 8443 du NAS ; si un proxy inverse (Nginx Proxy Manager…) occupe déjà le port 443, mettez REVERSE_PROXY=true",
			"domaine", cfg.Domain, "essai", attempt, "error", err)
		select {
		case <-ctx.Done():
			return
		case <-time.After(time.Duration(min(attempt, 6)) * 10 * time.Minute):
		}
	}
}

// publicAddress est l'adresse IPv4 publique de la box, annoncée par le relais TURN. Elle peut changer (DNS dynamique).
type publicAddress struct {
	ip atomic.Pointer[net.IP]

	mu        sync.Mutex
	source    string // "fixée", "DuckDNS" ou "DNS"
	checkedAt time.Time
	lastErr   string
}

// status renvoie, pour l'administration, l'origine de l'adresse, la date de la dernière vérification et l'erreur éventuelle.
func (p *publicAddress) status() (source string, checkedAt time.Time, lastErr string) {
	p.mu.Lock()
	defer p.mu.Unlock()
	return p.source, p.checkedAt, p.lastErr
}

func (p *publicAddress) record(source string, err error) {
	p.mu.Lock()
	defer p.mu.Unlock()
	p.source, p.checkedAt, p.lastErr = source, time.Now(), ""
	if err != nil {
		p.lastErr = err.Error()
	}
}

func (p *publicAddress) get() net.IP {
	if v := p.ip.Load(); v != nil {
		return *v
	}
	return nil
}

func (p *publicAddress) set(ip net.IP) { p.ip.Store(&ip) }

// watchPublicAddress tient à jour l'adresse publique : fixée (PUBLIC_IP), donnée par DuckDNS lors de la mise à jour,
// ou lue dans le DNS du domaine. Toutes les 5 minutes.
func watchPublicAddress(ctx context.Context, cfg Config, public *publicAddress, log *slog.Logger) {
	if cfg.PublicIP != "" {
		public.set(net.ParseIP(cfg.PublicIP).To4())
		public.record("fixée", nil)
		return
	}
	client := &http.Client{Timeout: 15 * time.Second}
	var last string
	for {
		var ip net.IP
		var err error
		source := "DNS"
		if cfg.DuckDNSToken != "" {
			source = "DuckDNS"
			ip, err = updateDuckDNS(ctx, client, "https://www.duckdns.org/update", cfg.Domain, cfg.DuckDNSToken)
		} else {
			ip, err = lookupIPv4(ctx, cfg.Domain)
		}
		public.record(source, err)
		switch {
		case err != nil:
			log.Warn("adresse publique inconnue", "error", err)
		case ip.String() != last:
			public.set(ip)
			last = ip.String()
			log.Info("adresse publique", "ip", last, "duckdns", cfg.DuckDNSToken != "")
		}
		select {
		case <-ctx.Done():
			return
		case <-time.After(5 * time.Minute):
		}
	}
}

func lookupIPv4(ctx context.Context, domain string) (net.IP, error) {
	ips, err := net.DefaultResolver.LookupIP(ctx, "ip4", domain)
	if err != nil {
		return nil, err
	}
	return ips[0].To4(), nil
}

// updateDuckDNS met à jour le domaine DuckDNS avec l'adresse vue par DuckDNS, et renvoie cette adresse.
// Réponse attendue (mode verbose) : "OK\n<ipv4>\n<ipv6>\nUPDATED|NOCHANGE".
func updateDuckDNS(ctx context.Context, client *http.Client, endpoint, domain, token string) (net.IP, error) {
	q := url.Values{}
	q.Set("domains", strings.TrimSuffix(domain, ".duckdns.org"))
	q.Set("token", token)
	q.Set("verbose", "true")
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, endpoint+"?"+q.Encode(), nil)
	if err != nil {
		return nil, err
	}
	resp, err := client.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	body, err := io.ReadAll(io.LimitReader(resp.Body, 1024))
	if err != nil {
		return nil, err
	}
	lines := strings.Split(strings.TrimSpace(string(body)), "\n")
	if len(lines) < 2 || strings.TrimSpace(lines[0]) != "OK" {
		return nil, errDuckDNS
	}
	ip := net.ParseIP(strings.TrimSpace(lines[1])).To4()
	if ip == nil {
		return nil, errDuckDNS
	}
	return ip, nil
}

var errDuckDNS = &duckError{}

type duckError struct{}

func (*duckError) Error() string {
	return "DuckDNS a refusé la mise à jour : vérifiez DOMAIN et DUCKDNS_TOKEN"
}

// certificateExpiry lit la date d'expiration du certificat Let's Encrypt en cache (zéro s'il n'y en a pas encore).
func certificateExpiry(ctx context.Context, manager *autocert.Manager, domain string) time.Time {
	if manager == nil {
		return time.Time{}
	}
	data, err := manager.Cache.Get(ctx, domain)
	if err != nil {
		return time.Time{}
	}
	for {
		var block *pem.Block
		block, data = pem.Decode(data)
		if block == nil {
			return time.Time{}
		}
		if block.Type == "CERTIFICATE" {
			if cert, err := x509.ParseCertificate(block.Bytes); err == nil {
				return cert.NotAfter
			}
		}
	}
}
