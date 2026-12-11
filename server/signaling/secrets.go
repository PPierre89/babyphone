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
	if cfg.EnrollmentFile != "" {
		code, err := loadOrCreate(cfg.DataDir, cfg.EnrollmentFile, newEnrollmentCode)
		if err != nil {
			return err
		}
		cfg.EnrollmentToken = code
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

// printBanner affiche, lisiblement dans le journal du conteneur, ce qu'il faut saisir sur le téléphone bébé.
func printBanner(w io.Writer, cfg Config) {
	line := strings.Repeat("=", 64)
	fmt.Fprintln(w, line)
	fmt.Fprintln(w, " Babyphone : serveur prêt (version "+version+")")
	if cfg.Domain != "" {
		fmt.Fprintln(w, " Adresse à saisir sur le téléphone bébé : "+cfg.Domain)
	} else {
		fmt.Fprintln(w, " Aucun DOMAIN : HTTP seulement sur "+cfg.ListenAddr+" (à placer derrière un proxy HTTPS)")
	}
	if cfg.EnrollmentToken != "" {
		fmt.Fprintln(w, " Code d'enrôlement                      : "+cfg.EnrollmentToken)
	} else {
		fmt.Fprintln(w, " Enrôlement fermé (ENROLLMENT_CLOSED)")
	}
	if cfg.TURNListen != "" {
		fmt.Fprintf(w, " Relais 4G : UDP %s et %d-%d à rediriger sur la box\n", strings.TrimPrefix(cfg.TURNListen, ":"), cfg.RelayMinPort, cfg.RelayMaxPort)
	}
	fmt.Fprintln(w, line)
}
