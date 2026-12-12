package main

import (
	"bufio"
	"encoding/json"
	"errors"
	"os"
	"path/filepath"
	"sync"
	"time"
)

// Event est une ligne du journal affiché dans l'administration. Jamais de contenu de message.
type Event struct {
	At     time.Time `json:"at"`
	Kind   string    `json:"kind"`
	Family string    `json:"family,omitempty"`
	Device string    `json:"device,omitempty"`
	Detail string    `json:"detail,omitempty"`
}

const (
	eventConnect    = "Connexion"
	eventDisconnect = "Déconnexion"
	eventRefused    = "Refus"
	eventEnroll     = "Enrôlement"
	eventSync       = "Synchronisation"
	eventAdmin      = "Administration"
	eventRelay      = "Relais 4G"
)

// eventKinds : valeurs proposées dans le filtre du journal.
var eventKinds = []string{eventConnect, eventDisconnect, eventRefused, eventEnroll, eventSync, eventRelay, eventAdmin}

// EventLog garde les derniers événements en mémoire et, si un dossier est donné, dans events.jsonl
// (une ligne JSON par événement) : le journal survit aux redémarrages et aux mises à jour du conteneur.
type EventLog struct {
	mu      sync.Mutex
	items   []Event
	max     int
	path    string
	written int // lignes du fichier depuis le dernier compactage
}

// NewEventLog : journal en mémoire seulement.
func NewEventLog(max int) *EventLog { return &EventLog{max: max} }

// OpenEventLog relit le journal du dossier de données ; un fichier abîmé est ignoré ligne par ligne.
func OpenEventLog(dir string, max int) (*EventLog, error) {
	l := &EventLog{max: max, path: filepath.Join(dir, "events.jsonl")}
	f, err := os.Open(l.path)
	if errors.Is(err, os.ErrNotExist) {
		return l, nil
	}
	if err != nil {
		return nil, err
	}
	defer f.Close()
	scanner := bufio.NewScanner(f)
	for scanner.Scan() {
		var e Event
		if json.Unmarshal(scanner.Bytes(), &e) == nil && !e.At.IsZero() {
			l.items = append(l.items, e)
			l.written++
		}
	}
	if len(l.items) > l.max {
		l.items = l.items[len(l.items)-l.max:]
	}
	return l, scanner.Err()
}

func (l *EventLog) Add(kind, family, device, detail string) {
	if l == nil {
		return
	}
	l.mu.Lock()
	defer l.mu.Unlock()
	e := Event{At: time.Now(), Kind: kind, Family: family, Device: device, Detail: detail}
	l.items = append(l.items, e)
	if len(l.items) > l.max {
		l.items = l.items[len(l.items)-l.max:]
	}
	if l.path == "" {
		return
	}
	// Au-delà de deux fois la taille gardée, on réécrit le fichier avec les seuls événements conservés.
	if l.written >= 2*l.max {
		if l.rewriteLocked() == nil {
			return
		}
	}
	line, _ := json.Marshal(e)
	f, err := os.OpenFile(l.path, os.O_APPEND|os.O_CREATE|os.O_WRONLY, 0o600)
	if err != nil {
		return // journal sur disque au mieux : le serveur continue sans
	}
	if _, err := f.Write(append(line, '\n')); err == nil {
		l.written++
	}
	_ = f.Close()
}

func (l *EventLog) rewriteLocked() error {
	tmp := l.path + ".tmp"
	f, err := os.OpenFile(tmp, os.O_CREATE|os.O_TRUNC|os.O_WRONLY, 0o600)
	if err != nil {
		return err
	}
	w := bufio.NewWriter(f)
	for _, e := range l.items {
		line, _ := json.Marshal(e)
		_, _ = w.Write(append(line, '\n'))
	}
	if err := w.Flush(); err != nil {
		_ = f.Close()
		return err
	}
	if err := f.Close(); err != nil {
		return err
	}
	if err := os.Rename(tmp, l.path); err != nil {
		return err
	}
	l.written = len(l.items)
	return nil
}

// Recent renvoie les événements du plus récent au plus ancien.
func (l *EventLog) Recent() []Event {
	l.mu.Lock()
	defer l.mu.Unlock()
	out := make([]Event, len(l.items))
	for i, e := range l.items {
		out[len(l.items)-1-i] = e
	}
	return out
}

// Last renvoie le dernier événement de ce type (zéro s'il n'y en a pas).
func (l *EventLog) Last(kind string) Event {
	l.mu.Lock()
	defer l.mu.Unlock()
	for i := len(l.items) - 1; i >= 0; i-- {
		if l.items[i].Kind == kind {
			return l.items[i]
		}
	}
	return Event{}
}
