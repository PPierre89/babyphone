package main

import (
	"context"
	"encoding/json"
	"errors"
	"os"
	"path/filepath"
	"sort"
	"sync"
	"time"
)

// DayStats : activité d'une journée, pour l'administration. Uniquement des compteurs, jamais de contenu.
type DayStats struct {
	Day         string `json:"day"` // AAAA-MM-JJ, heure locale du NAS
	Connections int    `json:"connections"`
	Refusals    int    `json:"refusals"`
	Alerts      int    `json:"alerts"` // alertes relayées par le NAS (le contenu reste chiffré)
	Relays      int    `json:"relays"` // sessions du relais 4G
}

type statField int

const (
	statConnection statField = iota
	statRefusal
	statAlert
	statRelay
)

const statsDays = 60

// Stats compte l'activité par jour, conservée dans stats.json (écrit au plus une fois par minute).
type Stats struct {
	mu        sync.Mutex
	path      string
	days      map[string]*DayStats
	lastRelay time.Time
	dirty     bool
	now       func() time.Time
}

type statsFile struct {
	Days      []*DayStats `json:"days"`
	LastRelay time.Time   `json:"lastRelay"`
}

// OpenStats relit les compteurs ; dir vide : en mémoire seulement.
func OpenStats(dir string) (*Stats, error) {
	s := &Stats{days: map[string]*DayStats{}, now: time.Now}
	if dir == "" {
		return s, nil
	}
	s.path = filepath.Join(dir, "stats.json")
	data, err := os.ReadFile(s.path)
	if errors.Is(err, os.ErrNotExist) {
		return s, nil
	}
	if err != nil {
		return nil, err
	}
	var f statsFile
	if err := json.Unmarshal(data, &f); err != nil {
		return s, nil // compteurs perdus, sans gravité
	}
	for _, d := range f.Days {
		if d != nil && d.Day != "" {
			s.days[d.Day] = d
		}
	}
	s.lastRelay = f.LastRelay
	return s, nil
}

func (s *Stats) Add(field statField) {
	if s == nil {
		return
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	now := s.now()
	key := now.Local().Format("2006-01-02")
	d := s.days[key]
	if d == nil {
		d = &DayStats{Day: key}
		s.days[key] = d
		s.trimLocked(now)
	}
	switch field {
	case statConnection:
		d.Connections++
	case statRefusal:
		d.Refusals++
	case statAlert:
		d.Alerts++
	case statRelay:
		d.Relays++
		s.lastRelay = now
	}
	s.dirty = true
}

func (s *Stats) trimLocked(now time.Time) {
	limit := now.Local().AddDate(0, 0, -statsDays).Format("2006-01-02")
	for k := range s.days {
		if k < limit {
			delete(s.days, k)
		}
	}
}

// Last renvoie les n derniers jours, du plus récent au plus ancien, jours sans activité compris.
func (s *Stats) Last(n int) []DayStats {
	if s == nil {
		return nil
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	now := s.now().Local()
	out := make([]DayStats, 0, n)
	for i := 0; i < n; i++ {
		key := now.AddDate(0, 0, -i).Format("2006-01-02")
		if d := s.days[key]; d != nil {
			out = append(out, *d)
		} else {
			out = append(out, DayStats{Day: key})
		}
	}
	return out
}

// LastRelay : dernière session du relais 4G, preuve que les ports UDP de la box sont bien redirigés.
func (s *Stats) LastRelay() time.Time {
	if s == nil {
		return time.Time{}
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.lastRelay
}

// Flush écrit les compteurs s'ils ont changé.
func (s *Stats) Flush() error {
	if s == nil || s.path == "" {
		return nil
	}
	s.mu.Lock()
	if !s.dirty {
		s.mu.Unlock()
		return nil
	}
	f := statsFile{LastRelay: s.lastRelay}
	for _, d := range s.days {
		c := *d
		f.Days = append(f.Days, &c)
	}
	s.dirty = false
	s.mu.Unlock()
	sort.Slice(f.Days, func(i, j int) bool { return f.Days[i].Day < f.Days[j].Day })
	data, err := json.Marshal(f)
	if err != nil {
		return err
	}
	tmp := s.path + ".tmp"
	if err := os.WriteFile(tmp, data, 0o600); err != nil {
		return err
	}
	return os.Rename(tmp, s.path)
}

// persistPeriodically écrit les compteurs et les dernières connexions chaque minute, puis une dernière fois à l'arrêt.
func persistPeriodically(ctx context.Context, stats *Stats, store *Store) {
	ticker := time.NewTicker(time.Minute)
	defer ticker.Stop()
	for {
		select {
		case <-ctx.Done():
			_ = stats.Flush()
			_ = store.Flush()
			return
		case <-ticker.C:
			_ = stats.Flush()
			_ = store.Flush()
		}
	}
}
