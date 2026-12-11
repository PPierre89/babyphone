package main

import (
	"encoding/json"
	"errors"
	"os"
	"path/filepath"
	"sync"
)

// Family regroupe les appareils autorisés d'une famille et leurs clés publiques (X.509, base64url).
// Owner est le téléphone bébé qui a enrôlé la famille : lui seul peut modifier la liste.
type Family struct {
	Owner   string            `json:"owner"`
	Devices map[string]string `json:"devices"`
}

// Store conserve les familles dans un fichier JSON. Aucun secret n'y figure : seulement des clés publiques.
type Store struct {
	mu       sync.Mutex
	path     string
	families map[string]*Family
}

var (
	errFamilyExists = errors.New("famille déjà enrôlée")
	errNotOwner     = errors.New("seul le téléphone bébé de la famille peut la modifier")
)

// OpenStore lit le fichier s'il existe. Un fichier illisible est une erreur : on ne repart pas de zéro en silence.
func OpenStore(dir string) (*Store, error) {
	s := &Store{path: filepath.Join(dir, "families.json"), families: map[string]*Family{}}
	data, err := os.ReadFile(s.path)
	if errors.Is(err, os.ErrNotExist) {
		return s, nil
	}
	if err != nil {
		return nil, err
	}
	if err := json.Unmarshal(data, &s.families); err != nil {
		return nil, err
	}
	return s, nil
}

// Key renvoie la clé publique enregistrée pour un appareil.
func (s *Store) Key(family, device string) (string, bool) {
	s.mu.Lock()
	defer s.mu.Unlock()
	f := s.families[family]
	if f == nil {
		return "", false
	}
	k, ok := f.Devices[device]
	return k, ok
}

// IsOwner indique si l'appareil a enrôlé la famille.
func (s *Store) IsOwner(family, device string) bool {
	s.mu.Lock()
	defer s.mu.Unlock()
	f := s.families[family]
	return f != nil && f.Owner == device
}

// Enroll crée une famille avec son premier appareil. Réenrôler le même appareil avec la même clé est sans effet.
func (s *Store) Enroll(family, device, key string) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	if f := s.families[family]; f != nil {
		if f.Owner == device && f.Devices[device] == key {
			return nil
		}
		return errFamilyExists
	}
	s.families[family] = &Family{Owner: device, Devices: map[string]string{device: key}}
	return s.saveLocked()
}

// Sync remplace la liste des appareils de la famille (hors propriétaire) et renvoie ceux qui ont été retirés.
func (s *Store) Sync(family, owner string, devices map[string]string) ([]string, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	f := s.families[family]
	if f == nil || f.Owner != owner {
		return nil, errNotOwner
	}
	next := map[string]string{owner: f.Devices[owner]}
	for id, key := range devices {
		if id != owner {
			next[id] = key
		}
	}
	var removed []string
	for id := range f.Devices {
		if _, ok := next[id]; !ok {
			removed = append(removed, id)
		}
	}
	f.Devices = next
	return removed, s.saveLocked()
}

// saveLocked écrit atomiquement (fichier temporaire puis renommage), lisible par le seul service.
func (s *Store) saveLocked() error {
	data, err := json.MarshalIndent(s.families, "", "  ")
	if err != nil {
		return err
	}
	tmp := s.path + ".tmp"
	if err := os.WriteFile(tmp, data, 0o600); err != nil {
		return err
	}
	return os.Rename(tmp, s.path)
}
