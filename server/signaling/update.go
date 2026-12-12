package main

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"time"
)

// releasesURL : dernière version publiée, lue sur l'API publique de GitHub (aucun compte, aucune donnée envoyée).
var releasesURL = "https://api.github.com/repos/PPierre89/babyphone/releases/latest"

// releasesPage : où télécharger la mise à jour (affiché dans l'administration).
const releasesPage = "https://github.com/PPierre89/babyphone/releases/latest"

// updateStatus retient le résultat de la dernière vérification de mise à jour.
type updateStatus struct {
	mu      sync.Mutex
	latest  string
	checked time.Time
	err     string
}

func (u *updateStatus) get() (latest string, checked time.Time, errText string) {
	if u == nil {
		return "", time.Time{}, ""
	}
	u.mu.Lock()
	defer u.mu.Unlock()
	return u.latest, u.checked, u.err
}

func (u *updateStatus) set(latest string, err error) {
	u.mu.Lock()
	defer u.mu.Unlock()
	u.checked = time.Now()
	if err != nil {
		u.err = err.Error()
		return
	}
	u.latest, u.err = latest, ""
}

var semverPattern = regexp.MustCompile(`^v?(\d+)\.(\d+)\.(\d+)$`)

func parseSemver(v string) ([3]int, bool) {
	m := semverPattern.FindStringSubmatch(strings.TrimSpace(v))
	if m == nil {
		return [3]int{}, false
	}
	var out [3]int
	for i := range out {
		n, err := strconv.Atoi(m[i+1])
		if err != nil {
			return [3]int{}, false
		}
		out[i] = n
	}
	return out, true
}

// updateAvailable : la version publiée est plus récente que celle qui tourne. Une version de
// développement (edge, dev) n'est jamais signalée comme dépassée : elle suit main.
func updateAvailable(current, latest string) bool {
	c, ok := parseSemver(current)
	l, ok2 := parseSemver(latest)
	if !ok || !ok2 {
		return false
	}
	for i := range c {
		if l[i] != c[i] {
			return l[i] > c[i]
		}
	}
	return false
}

func checkUpdate(ctx context.Context, client *http.Client) (string, error) {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, releasesURL, nil)
	if err != nil {
		return "", err
	}
	req.Header.Set("Accept", "application/vnd.github+json")
	req.Header.Set("User-Agent", "babyphone-nas/"+version)
	resp, err := client.Do(req)
	if err != nil {
		return "", err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return "", fmt.Errorf("GitHub a répondu %d", resp.StatusCode)
	}
	var release struct {
		Tag string `json:"tag_name"`
	}
	if err := json.NewDecoder(io.LimitReader(resp.Body, 1<<20)).Decode(&release); err != nil {
		return "", err
	}
	if _, ok := parseSemver(release.Tag); !ok {
		return "", fmt.Errorf("version publiée illisible : %q", release.Tag)
	}
	return strings.TrimPrefix(release.Tag, "v"), nil
}

// watchUpdates vérifie une fois par jour s'il existe une version plus récente (désactivable : UPDATE_CHECK=false).
func watchUpdates(ctx context.Context, u *updateStatus, log *slog.Logger) {
	client := &http.Client{Timeout: 15 * time.Second}
	wait := time.Minute
	for {
		select {
		case <-ctx.Done():
			return
		case <-time.After(wait):
		}
		latest, err := checkUpdate(ctx, client)
		u.set(latest, err)
		if err != nil {
			log.Warn("vérification des mises à jour impossible", "error", err)
		} else if updateAvailable(version, latest) {
			log.Info("mise à jour disponible", "version", version, "disponible", latest, "page", releasesPage)
		}
		wait = 24 * time.Hour
	}
}
