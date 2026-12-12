package main

import (
	"context"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"strings"
	"time"
)

// check est une ligne de la page Diagnostic.
type check struct {
	Status string // ok, warn, bad ou info
	Title  string
	Detail string
	Hint   string
}

func defaultLookupIP(ctx context.Context, host string) ([]net.IP, error) {
	addrs, err := net.DefaultResolver.LookupIPAddr(ctx, host)
	if err != nil {
		return nil, err
	}
	ips := make([]net.IP, 0, len(addrs))
	for _, a := range addrs {
		ips = append(ips, a.IP)
	}
	return ips, nil
}

// defaultProbe appelle /healthz par le nom de domaine, comme le ferait un téléphone en 4G.
func defaultProbe(ctx context.Context, url string) error {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, url, nil)
	if err != nil {
		return err
	}
	resp, err := (&http.Client{Timeout: 6 * time.Second}).Do(req)
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	body, _ := io.ReadAll(io.LimitReader(resp.Body, 64))
	if resp.StatusCode != http.StatusOK || strings.TrimSpace(string(body)) != "ok" {
		return fmt.Errorf("réponse inattendue (%d) : ce n'est pas le serveur babyphone qui répond", resp.StatusCode)
	}
	return nil
}

// diagnostics vérifie, dans l'ordre où l'on dépanne, tout ce qui conditionne l'écoute hors de la maison.
func (a *Admin) diagnostics(ctx context.Context) []check {
	rt := a.rt
	var out []check

	latest, checked, updErr := rt.updates.get()
	switch {
	case updateAvailable(version, latest):
		out = append(out, check{"warn", "Version du serveur", fmt.Sprintf("%s installée, %s disponible", version, latest),
			"Docker → Projet → babyphone : redéployer en téléchargeant de nouveau l'image (deploy/README.md, « Mettre à jour »)."})
	case latest != "":
		out = append(out, check{"ok", "Version du serveur", fmt.Sprintf("%s (dernière publiée : %s, vérifiée %s)", version, latest, frenchTime(checked)), ""})
	case updErr != "":
		out = append(out, check{"info", "Version du serveur", version + " (vérification des mises à jour impossible : " + updErr + ")", ""})
	default:
		out = append(out, check{"info", "Version du serveur", version, ""})
	}

	domain := rt.cfg.Domain
	if domain == "" {
		return append(out, check{"bad", "Nom de domaine", "aucun (variable DOMAIN)",
			"Sans domaine, les téléphones ne trouvent pas le NAS hors de la maison : renseignez DOMAIN dans le projet Docker."})
	}
	out = append(out, check{"ok", "Nom de domaine", domain, ""})

	public := rt.public.get()
	source, publicChecked, publicErr := rt.public.status()
	switch {
	case publicErr != "":
		out = append(out, check{"bad", "Adresse publique de la box", publicErr, "Vérifiez DOMAIN et DUCKDNS_TOKEN."})
	case public == nil:
		out = append(out, check{"warn", "Adresse publique de la box", "pas encore connue", "Patientez une minute après le démarrage, puis rechargez."})
	default:
		out = append(out, check{"ok", "Adresse publique de la box", fmt.Sprintf("%s (%s, %s)", public, source, frenchTime(publicChecked)), ""})
	}

	lctx, cancel := context.WithTimeout(ctx, 4*time.Second)
	ips, err := a.lookupIP(lctx, domain)
	cancel()
	switch {
	case err != nil:
		out = append(out, check{"bad", "DNS", domain + " ne se résout pas : " + err.Error(), "Vérifiez le domaine chez DuckDNS (ou votre DNS dynamique)."})
	case public != nil && !containsIP(ips, public):
		out = append(out, check{"bad", "DNS", fmt.Sprintf("%s pointe vers %s, la box est en %s", domain, joinIPs(ips), public),
			"Le DNS dynamique n'est pas à jour : vérifiez DUCKDNS_TOKEN, ou l'outil qui met à jour le domaine."})
	default:
		out = append(out, check{"ok", "DNS", domain + " → " + joinIPs(ips), ""})
	}

	if rt.cfg.ReverseProxy {
		out = append(out, check{"info", "Certificat HTTPS", "fourni par le proxy inverse (REVERSE_PROXY)", ""})
	} else {
		cctx, cancel := context.WithTimeout(ctx, 2*time.Second)
		expiry := certificateExpiry(cctx, rt.certs, domain)
		cancel()
		switch {
		case expiry.IsZero():
			out = append(out, check{"bad", "Certificat HTTPS", "pas encore obtenu",
				"Redirigez le port 443 de la box vers le port 8443 du NAS. Si Nginx Proxy Manager occupe déjà le port 443 : REVERSE_PROXY=true (deploy/README.md)."})
		case time.Until(expiry) < 7*24*time.Hour:
			out = append(out, check{"warn", "Certificat HTTPS", "expire le " + frenchTime(expiry), "Le renouvellement est automatique : vérifiez que le port 443 est toujours redirigé."})
		default:
			out = append(out, check{"ok", "Certificat HTTPS", "valide jusqu'au " + frenchTime(expiry), ""})
		}
	}

	pctx, cancel := context.WithTimeout(ctx, 7*time.Second)
	err = a.probe(pctx, "https://"+domain+"/healthz")
	cancel()
	if err == nil {
		out = append(out, check{"ok", "Accès des téléphones", "https://" + domain + " répond, certificat valide", ""})
	} else {
		var dns *net.DNSError
		hint := "Ce test part du NAS et repasse par la box : certaines box ne savent pas le faire. Testez depuis un téléphone en 4G : https://" + domain + "/healthz doit afficher « ok »."
		if errors.As(err, &dns) {
			hint = "Le domaine ne se résout pas depuis le NAS : vérifiez le DNS du NAS (UGOS Pro → Réseau)."
		}
		out = append(out, check{"warn", "Accès des téléphones", err.Error(), hint})
	}

	if rt.relay == nil {
		out = append(out, check{"info", "Relais 4G", "désactivé : l'écoute à distance ne passe que si les réseaux le permettent", ""})
	} else {
		ports := fmt.Sprintf("UDP %s et %d-%d", strings.TrimPrefix(rt.cfg.TURNListen, ":"), rt.cfg.RelayMinPort, rt.cfg.RelayMaxPort)
		if last := rt.stats.LastRelay(); last.IsZero() {
			out = append(out, check{"warn", "Relais 4G", "jamais utilisé pour l'instant (" + ports + ")",
				"Pour l'essayer : téléphone parent en 4G, Wi-Fi coupé, puis Écouter. Sans son : redirigez " + ports + " vers le NAS, sur chaque routeur s'il y en a deux."})
		} else {
			out = append(out, check{"ok", "Relais 4G", fmt.Sprintf("dernière session %s, %d ouverte(s) en ce moment (%s)", frenchTime(last), rt.relay.Active(), ports), ""})
		}
	}

	families := rt.store.Families()
	_, open, _ := rt.enroll.Snapshot()
	switch {
	case open && len(families) > 0:
		out = append(out, check{"warn", "Enrôlement", "ouvert alors que des familles existent déjà", "Fermez-le depuis le tableau de bord : il ne sert qu'à ajouter un téléphone bébé."})
	case open:
		out = append(out, check{"info", "Enrôlement", "ouvert, en attente du premier téléphone bébé", ""})
	default:
		out = append(out, check{"ok", "Enrôlement", "fermé", ""})
	}
	out = append(out, check{"info", "Familles", fmt.Sprintf("%d famille(s), %d téléphone(s) connecté(s)", len(families), rt.hub.Connections()), ""})

	if a.initialPassword() != "" {
		out = append(out, check{"warn", "Mot de passe de l'administration", "mot de passe initial toujours en place", "Changez-le (menu Mot de passe)."})
	} else {
		out = append(out, check{"ok", "Mot de passe de l'administration", "personnalisé", ""})
	}
	return out
}

func containsIP(ips []net.IP, want net.IP) bool {
	for _, ip := range ips {
		if ip.Equal(want) {
			return true
		}
	}
	return false
}

func joinIPs(ips []net.IP) string {
	parts := make([]string, 0, len(ips))
	for _, ip := range ips {
		parts = append(parts, ip.String())
	}
	return strings.Join(parts, ", ")
}
