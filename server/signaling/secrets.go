package main

import (
	"crypto/rand"
	"encoding/base32"
	"errors"
	"fmt"
	"io"
	"os"
	"path/filepath"
	"strings"
)

// Alphabet de Crockford : ni I, ni L, ni O, ni U, pour recopier le code sans erreur sur un téléphone.
var codeAlphabet = base32.NewEncoding("0123456789ABCDEFGHJKMNPQRSTVWXYZ").WithPadding(base32.NoPadding)

// newEnrollmentCode renvoie un code de 25 caractères (125 bits) groupés par 5 : 7KQ4M-2XDPA-…
func newEnrollmentCode() string {
	text := codeAlphabet.EncodeToString(randomBytes(16))[:25]
	var groups []string
	for i := 0; i < len(text); i += 5 {
		groups = append(groups, text[i:i+5])
	}
	return strings.Join(groups, "-")
}

// normalizeCode rend la saisie tolérante : majuscules, sans espaces ni tirets, O lu comme 0, I et L comme 1.
func normalizeCode(s string) string {
	return strings.Map(func(r rune) rune {
		if r >= 'a' && r <= 'z' {
			r = r - 'a' + 'A'
		}
		switch r {
		case ' ', '-', '\t':
			return -1
		case 'O':
			return '0'
		case 'I', 'L':
			return '1'
		}
		return r
	}, s)
}

func randomBytes(n int) []byte {
	buf := make([]byte, n)
	if _, err := io.ReadFull(rand.Reader, buf); err != nil {
		panic(err)
	}
	return buf
}

// loadOrCreate lit un secret dans le dossier de données, ou le crée (lisible par le seul service).
func loadOrCreate(dir, name string, generate func() string) (string, error) {
	path := filepath.Join(dir, name)
	data, err := os.ReadFile(path)
	if err == nil {
		if v := strings.TrimSpace(string(data)); v != "" {
			return v, nil
		}
	} else if !errors.Is(err, os.ErrNotExist) {
		return "", err
	}
	value := generate()
	tmp := path + ".tmp"
	if err := os.WriteFile(tmp, []byte(value+"\n"), 0o600); err != nil {
		return "", fmt.Errorf("écriture de %s : %w", name, err)
	}
	return value, os.Rename(tmp, path)
}

// prepareSecrets complète la configuration avec les secrets conservés dans DataDir.
func prepareSecrets(cfg *Config) error {
	if err := os.MkdirAll(cfg.DataDir, 0o700); err != nil {
		return err
	}
	if cfg.TURNListen != "" && cfg.TURNSecret == "" {
		secret, err := loadOrCreate(cfg.DataDir, "turn-secret.txt", func() string { return b64.EncodeToString(randomBytes(32)) })
		if err != nil {
			return err
		}
		cfg.TURNSecret = secret
	}
	return nil
}

// bannerInfo rassemble ce qu'affiche la bannière de démarrage.
type bannerInfo struct {
	Code             string
	Open             bool
	AdminAddr        string // "" si l'administration est désactivée
	AdminPassword    string // mot de passe initial, tant qu'il n'a pas été changé
	AdminFingerprint string
}

// printBanner affiche, lisiblement dans le journal du conteneur, ce qu'il faut saisir sur le téléphone bébé
// et comment ouvrir l'administration.
func printBanner(w io.Writer, cfg Config, info bannerInfo) {
	line := strings.Repeat("=", 64)
	fmt.Fprintln(w, line)
	fmt.Fprintln(w, " Babyphone : serveur prêt (version "+version+")")
	if cfg.Domain != "" {
		fmt.Fprintln(w, " Adresse à saisir sur le téléphone bébé : "+cfg.Domain)
		if cfg.ReverseProxy {
			fmt.Fprintln(w, " HTTPS fourni par votre proxy inverse : "+cfg.Domain+" → http://babyphone"+cfg.ListenAddr+", WebSockets activés")
		}
	} else {
		fmt.Fprintln(w, " Aucun DOMAIN : HTTP seulement sur "+cfg.ListenAddr+" (à placer derrière un proxy HTTPS)")
	}
	if info.Open {
		fmt.Fprintln(w, " Code d'enrôlement                      : "+info.Code)
	} else {
		fmt.Fprintln(w, " Enrôlement fermé (à rouvrir dans l'administration)")
	}
	if cfg.TURNListen != "" {
		fmt.Fprintf(w, " Relais 4G : UDP %s et %d-%d à rediriger sur la box\n", strings.TrimPrefix(cfg.TURNListen, ":"), cfg.RelayMinPort, cfg.RelayMaxPort)
	}
	if info.AdminAddr != "" {
		fmt.Fprintf(w, " Administration (Wi-Fi de la maison uniquement) : https://<adresse IP du NAS>:%s\n", strings.TrimPrefix(info.AdminAddr, ":"))
		if info.AdminPassword != "" {
			fmt.Fprintln(w, " Mot de passe initial de l'administration : "+info.AdminPassword)
		}
		fmt.Fprintln(w, " Empreinte du certificat de l'administration :")
		fmt.Fprintln(w, "   "+info.AdminFingerprint)
	}
	fmt.Fprintln(w, line)
}
