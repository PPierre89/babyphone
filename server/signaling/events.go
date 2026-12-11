package main

import (
	"sync"
	"time"
)

// Event est une ligne du journal affiché dans l'administration. Jamais de contenu de message.
type Event struct {
	At     time.Time
	Kind   string
	Family string
	Device string
	Detail string
}

const (
	eventConnect    = "Connexion"
	eventDisconnect = "Déconnexion"
	eventRefused    = "Refus"
	eventEnroll     = "Enrôlement"
	eventSync       = "Synchronisation"
	eventAdmin      = "Administration"
)

// EventLog garde en mémoire les derniers événements (perdus au redémarrage : rien n'est écrit sur disque).
type EventLog struct {
	mu    sync.Mutex
	items []Event
	max   int
}

func NewEventLog(max int) *EventLog { return &EventLog{max: max} }

func (l *EventLog) Add(kind, family, device, detail string) {
	if l == nil {
		return
	}
	l.mu.Lock()
	defer l.mu.Unlock()
	l.items = append(l.items, Event{At: time.Now(), Kind: kind, Family: family, Device: device, Detail: detail})
	if len(l.items) > l.max {
		l.items = l.items[len(l.items)-l.max:]
	}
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
