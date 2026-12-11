package main

import (
	"encoding/json"
	"errors"
	"os"
	"path/filepath"
	"sort"
	"sync"
)

// Family regroupe les appareils autorisés d'une famille et leurs clés publiques (X.509, base64url).
// Owner est le téléphone bébé qui a enrôlé la famille : lui seul peut modifier la liste.
type Family struct {
	Owner   string            `json:"owner"`
	Devices map[string]string `json:"devices"`
	// Names : noms donnés par le téléphone bébé (« Chambre », « Pierre »), pour l'administration.
	Names map[string]string `json:"names,omitempty"`
	// Blocked : appareils bloqués par l'administrateur du NAS ; le téléphone bébé ne peut pas les réautoriser.
	Blocked map[string]bool `json:"blocked,omitempty"`
}

// DeviceView et FamilyView sont des copies destinées à l'affichage.
type DeviceView struct {
	ID      string
	Name    string
	Owner   bool
	Blocked bool
}

type FamilyView struct {
	ID      string
	Devices []DeviceView
}

// Store conserve les familles dans un fichier JSON. Aucun secret n'y figure : seulement des clés publiques.
type Store struct {
	mu       sync.Mutex
	path     string
	families map[string]*Family
}

var (
	errFamilyExists  = errors.New("famille déjà enrôlée")
	errNotOwner      = errors.New("seul le téléphone bébé de la famille peut la modifier")
	errUnknownDevice = errors.New("appareil inconnu")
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

// IsBlocked indique si l'administrateur a bloqué cet appareil.
func (s *Store) IsBlocked(family, device string) bool {
	s.mu.Lock()
	defer s.mu.Unlock()
	f := s.families[family]
	return f != nil && f.Blocked[device]
}

// SetBlocked bloque ou débloque un appareil connu de la famille.
func (s *Store) SetBlocked(family, device string, blocked bool) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	f := s.families[family]
	if f == nil {
		return errUnknownDevice
	}
	if _, ok := f.Devices[device]; !ok {
		return errUnknownDevice
	}
	if f.Blocked == nil {
		f.Blocked = map[string]bool{}
	}
	if blocked {
		f.Blocked[device] = true
	} else {
		delete(f.Blocked, device)
	}
	return s.saveLocked()
}

// DeleteFamily efface une famille ; son téléphone bébé devra la réenrôler. Renvoie les appareils concernés.
func (s *Store) DeleteFamily(family string) ([]string, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	f := s.families[family]
	if f == nil {
		return nil, errUnknownDevice
	}
	ids := make([]string, 0, len(f.Devices))
	for id := range f.Devices {
		ids = append(ids, id)
	}
	delete(s.families, family)
	return ids, s.saveLocked()
}

// Families renvoie une copie triée, pour l'affichage.
func (s *Store) Families() []FamilyView {
	s.mu.Lock()
	defer s.mu.Unlock()
	out := make([]FamilyView, 0, len(s.families))
	for id, f := range s.families {
		view := FamilyView{ID: id}
		for dev := range f.Devices {
			view.Devices = append(view.Devices, DeviceView{ID: dev, Name: f.Names[dev], Owner: dev == f.Owner, Blocked: f.Blocked[dev]})
		}
		sort.Slice(view.Devices, func(i, j int) bool {
			a, b := view.Devices[i], view.Devices[j]
			if a.Owner != b.Owner {
				return a.Owner
			}
			return a.Name+a.ID < b.Name+b.ID
		})
		out = append(out, view)
	}
	sort.Slice(out, func(i, j int) bool { return out[i].ID < out[j].ID })
	return out
}

// Name renvoie le nom connu d'un appareil, ou "".
func (s *Store) Name(family, device string) string {
	s.mu.Lock()
	defer s.mu.Unlock()
	if f := s.families[family]; f != nil {
		return f.Names[device]
	}
	return ""
}

// Sync remplace la liste des appareils de la famille (hors propriétaire) et renvoie ceux qui ont été retirés.
// names (facultatif) associe un nom lisible à chaque appareil, propriétaire compris.
func (s *Store) Sync(family, owner string, devices map[string]string, names map[string]string) ([]string, error) {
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
	f.Names = map[string]string{}
	for id, name := range names {
		if _, ok := next[id]; ok && name != "" {
			f.Names[id] = name
		}
	}
	for id := range f.Blocked {
		if _, ok := next[id]; !ok {
			delete(f.Blocked, id)
		}
	}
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
