package main

import (
	"encoding/json"
	"errors"
	"os"
	"path/filepath"
	"strings"
	"sync"
)

// Enrollment est le code qui permet à un téléphone bébé de créer sa famille sur ce NAS.
// Il est généré au premier lancement, conservé dans le dossier de données, et peut être
// renouvelé ou fermé depuis l'interface d'administration.
type Enrollment struct {
	mu    sync.Mutex
	path  string
	code  string
	open  bool
	fixed bool // imposé par ENROLLMENT_TOKEN : non modifiable depuis l'administration
}

type enrollmentFile struct {
	Code string `json:"code"`
	Open bool   `json:"open"`
}

var errEnrollmentFixed = errors.New("code imposé par ENROLLMENT_TOKEN")

// NewEnrollment lit l'état enregistré. ENROLLMENT_TOKEN impose le code ; ENROLLMENT_CLOSED ferme
// l'enrôlement à chaque démarrage (l'administration peut le rouvrir jusqu'au prochain).
func NewEnrollment(dir, envCode string, envClosed bool) (*Enrollment, error) {
	e := &Enrollment{path: filepath.Join(dir, "enrollment.json"), open: true}
	data, err := os.ReadFile(e.path)
	switch {
	case err == nil:
		var f enrollmentFile
		if err := json.Unmarshal(data, &f); err != nil {
			return nil, err
		}
		e.code, e.open = f.Code, f.Open
	case errors.Is(err, os.ErrNotExist):
		// Reprise du fichier de la version précédente, s'il existe.
		if old, err := os.ReadFile(filepath.Join(dir, "enrollment-code.txt")); err == nil {
			e.code = strings.TrimSpace(string(old))
		}
	default:
		return nil, err
	}
	if envCode != "" {
		e.code, e.fixed = envCode, true
	}
	if e.code == "" {
		e.code = newEnrollmentCode()
	}
	if envClosed {
		e.open = false
	}
	return e, e.saveLocked()
}

// Accepts compare en temps constant ; un code est refusé si l'enrôlement est fermé.
func (e *Enrollment) Accepts(token string) bool {
	e.mu.Lock()
	code, open := e.code, e.open
	e.mu.Unlock()
	return open && sameSecret(normalizeCode(token), normalizeCode(code))
}

func (e *Enrollment) Snapshot() (code string, open, fixed bool) {
	e.mu.Lock()
	defer e.mu.Unlock()
	return e.code, e.open, e.fixed
}

// Regenerate remplace le code : l'ancien ne permet plus de créer de famille (les familles existantes ne changent pas).
func (e *Enrollment) Regenerate() error {
	e.mu.Lock()
	defer e.mu.Unlock()
	if e.fixed {
		return errEnrollmentFixed
	}
	e.code = newEnrollmentCode()
	return e.saveLocked()
}

func (e *Enrollment) SetOpen(open bool) error {
	e.mu.Lock()
	defer e.mu.Unlock()
	e.open = open
	return e.saveLocked()
}

func (e *Enrollment) saveLocked() error {
	code := e.code
	if e.fixed {
		code = "" // un code imposé par l'environnement n'est pas recopié sur disque
	}
	data, _ := json.Marshal(enrollmentFile{Code: code, Open: e.open})
	tmp := e.path + ".tmp"
	if err := os.WriteFile(tmp, data, 0o600); err != nil {
		return err
	}
	return os.Rename(tmp, e.path)
}
