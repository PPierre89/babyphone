package main

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"log/slog"
	"regexp"
	"sort"
	"strings"
	"sync"
	"time"
	"unicode"

	"github.com/coder/websocket"
	"golang.org/x/time/rate"
)

// Message est l'enveloppe échangée avec les appareils (voir PROTOCOL.md).
// Le serveur ne lit que Type et To ; Payload lui est opaque (scellé par les téléphones) et n'est jamais journalisé.
type Message struct {
	Type    string          `json:"type"`
	To      string          `json:"to,omitempty"`
	From    string          `json:"from,omitempty"`
	Payload json.RawMessage `json:"payload,omitempty"`
}

// Types relayés entre appareils. Tout autre type est refusé.
var relayedTypes = map[string]bool{
	"offer":   true,
	"answer":  true,
	"ice":     true,
	"alert":   true,
	"status":  true,
	"hangup":  true,
	"command": true,
	"level":   true, // niveau sonore de la chambre, pour l'indicateur des parents
}

var idPattern = regexp.MustCompile(`^[A-Za-z0-9_-]{8,64}$`)

func validID(s string) bool { return idPattern.MatchString(s) }

// Limits regroupe les garde-fous appliqués à chaque connexion.
type Limits struct {
	MaxDevicesPerFamily int
	MaxMessageBytes     int64
	MessagesPerSecond   float64
	Burst               int
	WriteTimeout        time.Duration
	PingInterval        time.Duration
}

func DefaultLimits() Limits {
	return Limits{
		MaxDevicesPerFamily: 8,
		MaxMessageBytes:     64 << 10,
		MessagesPerSecond:   20,
		Burst:               40,
		WriteTimeout:        5 * time.Second,
		PingInterval:        20 * time.Second,
	}
}

type client struct {
	family    string
	device    string
	connected time.Time
	conn      *websocket.Conn
	send      chan []byte
	cancel    context.CancelFunc
}

// Hub met en relation les appareils authentifiés d'une même famille. Une famille ne voit jamais les autres.
type Hub struct {
	mu       sync.Mutex
	families map[string]map[string]*client
	cfg      Config
	store    *Store
	enroll   *Enrollment
	events   *EventLog
	stats    *Stats // facultatif (nil dans les tests)
	log      *slog.Logger
	// enrolls limite les tentatives d'enrôlement, tous appareils confondus (code deviné par force brute).
	enrolls *rate.Limiter
}

func NewHub(cfg Config, store *Store, enroll *Enrollment, events *EventLog, log *slog.Logger) *Hub {
	return &Hub{
		families: map[string]map[string]*client{},
		cfg:      cfg,
		store:    store,
		enroll:   enroll,
		events:   events,
		log:      log,
		enrolls:  rate.NewLimiter(rate.Every(10*time.Second), 5),
	}
}

// Online renvoie, par famille, les appareils connectés et l'heure de leur connexion.
func (h *Hub) Online() map[string]map[string]time.Time {
	h.mu.Lock()
	defer h.mu.Unlock()
	out := make(map[string]map[string]time.Time, len(h.families))
	for fam, members := range h.families {
		out[fam] = make(map[string]time.Time, len(members))
		for id, c := range members {
			out[fam][id] = c.connected
		}
	}
	return out
}

// Connections renvoie le nombre d'appareils connectés.
func (h *Hub) Connections() int {
	h.mu.Lock()
	defer h.mu.Unlock()
	n := 0
	for _, members := range h.families {
		n += len(members)
	}
	return n
}

// DisconnectFamily ferme toutes les connexions d'une famille (suppression par l'administrateur).
func (h *Hub) DisconnectFamily(family string) {
	h.mu.Lock()
	var targets []*client
	for _, c := range h.families[family] {
		targets = append(targets, c)
	}
	h.mu.Unlock()
	for _, c := range targets {
		c.cancel()
	}
}

var errFamilyFull = errors.New("famille complète")

// join enregistre le client. Si l'appareil était déjà connecté, l'ancienne connexion est fermée.
func (h *Hub) join(c *client) error {
	h.mu.Lock()
	members := h.families[c.family]
	if members == nil {
		members = map[string]*client{}
		h.families[c.family] = members
	}
	old := members[c.device]
	if old == nil && len(members) >= h.cfg.Limits.MaxDevicesPerFamily {
		h.mu.Unlock()
		return errFamilyFull
	}
	members[c.device] = c
	peers := make([]string, 0, len(members)-1)
	for id := range members {
		if id != c.device {
			peers = append(peers, id)
		}
	}
	h.mu.Unlock()

	if old != nil {
		old.cancel()
	}
	sort.Strings(peers)
	payload, _ := json.Marshal(map[string]any{
		"peers":      peers,
		"iceServers": turnCredentials(h.cfg.TURNSecret, h.cfg.TURNURLs, c.device, time.Now(), h.cfg.TURNTTL),
	})
	h.deliver(c, Message{Type: "welcome", Payload: payload})
	h.broadcast(c.family, c.device, Message{Type: "peer_joined", From: c.device})
	return nil
}

func (h *Hub) leave(c *client) {
	h.mu.Lock()
	members := h.families[c.family]
	if members[c.device] != c {
		h.mu.Unlock()
		return // déjà remplacé par une connexion plus récente
	}
	delete(members, c.device)
	if len(members) == 0 {
		delete(h.families, c.family)
	}
	h.mu.Unlock()
	h.broadcast(c.family, c.device, Message{Type: "peer_left", From: c.device})
}

// kick déconnecte un appareil (retiré de la famille, bloqué, ou à la demande de l'administrateur).
func (h *Hub) kick(family, device string) {
	h.mu.Lock()
	c := h.families[family][device]
	h.mu.Unlock()
	if c != nil {
		c.cancel()
	}
}

// route relaie un message d'un appareil vers un pair (To renseigné) ou vers toute la famille.
func (h *Hub) route(from *client, msg Message) {
	msg.From = from.device
	if msg.To == "" {
		h.broadcast(from.family, from.device, msg)
		return
	}
	h.mu.Lock()
	target := h.families[from.family][msg.To]
	h.mu.Unlock()
	if target == nil {
		h.deliver(from, errorMessage("peer_offline"))
		return
	}
	h.deliver(target, msg)
}

func (h *Hub) broadcast(family, except string, msg Message) {
	h.mu.Lock()
	targets := make([]*client, 0, len(h.families[family]))
	for id, c := range h.families[family] {
		if id != except {
			targets = append(targets, c)
		}
	}
	h.mu.Unlock()
	for _, t := range targets {
		h.deliver(t, msg)
	}
}

// deliver ne bloque jamais : un appareil trop lent est déconnecté plutôt que de ralentir les autres.
func (h *Hub) deliver(c *client, msg Message) {
	data, err := json.Marshal(msg)
	if err != nil {
		return
	}
	select {
	case c.send <- data:
	default:
		h.log.Warn("file d'envoi pleine, déconnexion", "family", c.family, "device", c.device)
		c.cancel()
	}
}

func errorMessage(code string) Message {
	payload, _ := json.Marshal(map[string]string{"code": code})
	return Message{Type: "error", Payload: payload}
}

// refuse envoie la raison du refus puis ferme la connexion.
func (h *Hub) refuse(ctx context.Context, conn *websocket.Conn, family, device, code string) {
	h.events.Add(eventRefused, family, device, code)
	h.stats.Add(statRefusal)
	data, _ := json.Marshal(errorMessage(code))
	wctx, cancel := context.WithTimeout(ctx, h.cfg.Limits.WriteTimeout)
	_ = conn.Write(wctx, websocket.MessageText, data)
	cancel()
	conn.Close(websocket.StatusPolicyViolation, code)
}

// authenticate envoie un défi et vérifie la réponse : signature d'un appareil connu (auth),
// ou création de la famille par son premier appareil avec le code d'enrôlement (enroll).
// Renvoie le code d'erreur à transmettre (ou "" si l'appareil est accepté) et la version de l'application déclarée.
func (h *Hub) authenticate(ctx context.Context, conn *websocket.Conn, family, device string) (code, app string) {
	code, app = h.checkAuth(ctx, conn, family, device)
	if !appVersionPattern.MatchString(app) {
		app = ""
	}
	return code, app
}

// appVersionPattern : version de l'application, affichée telle quelle dans l'administration.
var appVersionPattern = regexp.MustCompile(`^[0-9A-Za-z.+_-]{1,40}$`)

func (h *Hub) checkAuth(ctx context.Context, conn *websocket.Conn, family, device string) (string, string) {
	nonce := newNonce()
	challenge, _ := json.Marshal(Message{Type: "challenge", Payload: json.RawMessage(`{"nonce":"` + nonce + `"}`)})
	wctx, cancel := context.WithTimeout(ctx, h.cfg.Limits.WriteTimeout)
	err := conn.Write(wctx, websocket.MessageText, challenge)
	cancel()
	if err != nil {
		return "unauthorized", ""
	}

	actx, cancel := context.WithTimeout(ctx, h.cfg.AuthTimeout)
	defer cancel()
	_, data, err := conn.Read(actx)
	if err != nil {
		return "unauthorized", ""
	}
	var msg Message
	var p struct {
		Signature string `json:"signature"`
		Token     string `json:"token"`
		PublicKey string `json:"publicKey"`
		App       string `json:"app"` // version de l'application (facultative, pour l'administration)
	}
	if json.Unmarshal(data, &msg) != nil || json.Unmarshal(msg.Payload, &p) != nil {
		return "unauthorized", ""
	}

	switch msg.Type {
	case "auth":
		key, ok := h.store.Key(family, device)
		if !ok {
			return "unknown_device", ""
		}
		if !verifySignature(key, family, device, nonce, p.Signature) {
			return "unauthorized", ""
		}
		if h.store.IsBlocked(family, device) {
			return "blocked", ""
		}
		return "", p.App
	case "enroll":
		if !h.enrolls.Allow() || !h.enroll.Accepts(p.Token) {
			h.log.Warn("enrôlement refusé", "family", family)
			return "enrollment_refused", ""
		}
		if !verifySignature(p.PublicKey, family, device, nonce, p.Signature) {
			return "unauthorized", ""
		}
		if err := h.store.Enroll(family, device, p.PublicKey); err != nil {
			if errors.Is(err, errFamilyExists) {
				return "family_exists", ""
			}
			h.log.Error("enregistrement impossible", "error", err)
			return "unauthorized", ""
		}
		if h.store.IsBlocked(family, device) {
			return "blocked", ""
		}
		h.log.Info("famille enrôlée", "family", family, "device", device)
		h.events.Add(eventEnroll, family, device, "")
		return "", p.App
	default:
		return "unauthorized", ""
	}
}

// syncDevices applique la liste des parents déclarée par le téléphone bébé propriétaire de la famille.
func (h *Hub) syncDevices(c *client, payload json.RawMessage) {
	var p struct {
		OwnerName string `json:"ownerName"`
		Devices   []struct {
			ID        string `json:"id"`
			PublicKey string `json:"publicKey"`
			Name      string `json:"name"`
		} `json:"devices"`
	}
	if json.Unmarshal(payload, &p) != nil || len(p.Devices) >= h.cfg.Limits.MaxDevicesPerFamily {
		h.deliver(c, errorMessage("invalid_message"))
		return
	}
	devices := map[string]string{}
	names := map[string]string{c.device: cleanName(p.OwnerName)}
	for _, d := range p.Devices {
		if !validID(d.ID) {
			h.deliver(c, errorMessage("invalid_message"))
			return
		}
		if _, err := parseKey(d.PublicKey); err != nil {
			h.deliver(c, errorMessage("invalid_message"))
			return
		}
		devices[d.ID] = d.PublicKey
		names[d.ID] = cleanName(d.Name)
	}
	removed, err := h.store.Sync(c.family, c.device, devices, names)
	if err != nil {
		h.deliver(c, errorMessage("not_owner"))
		return
	}
	for _, id := range removed {
		h.kick(c.family, id)
	}
	h.log.Info("appareils synchronisés", "family", c.family, "count", len(devices), "removed", len(removed))
	h.events.Add(eventSync, c.family, c.device, fmt.Sprintf("%d parent(s)", len(devices)))
}

// cleanName garde un nom lisible et court : pas de caractères de contrôle, 40 caractères au plus.
func cleanName(name string) string {
	name = strings.Map(func(r rune) rune {
		if unicode.IsControl(r) {
			return -1
		}
		return r
	}, strings.TrimSpace(name))
	if runes := []rune(name); len(runes) > 40 {
		name = string(runes[:40])
	}
	return name
}

// serve gère une connexion jusqu'à sa fermeture.
func (h *Hub) serve(ctx context.Context, conn *websocket.Conn, family, device string) {
	ctx, cancel := context.WithCancel(ctx)
	defer cancel()
	conn.SetReadLimit(h.cfg.Limits.MaxMessageBytes)

	code, app := h.authenticate(ctx, conn, family, device)
	if code != "" {
		h.refuse(ctx, conn, family, device, code)
		return
	}

	c := &client{family: family, device: device, connected: time.Now(), conn: conn, send: make(chan []byte, 64), cancel: cancel}
	if err := h.join(c); err != nil {
		h.refuse(ctx, conn, family, device, "family_full")
		return
	}
	defer h.leave(c)
	h.log.Info("appareil connecté", "family", family, "device", device, "app", app)
	detail := ""
	if app != "" {
		detail = "application " + app
	}
	h.events.Add(eventConnect, family, device, detail)
	h.stats.Add(statConnection)
	_ = h.store.Seen(family, device, app, time.Now())
	defer func() {
		_ = h.store.Seen(family, device, "", time.Now())
		h.events.Add(eventDisconnect, family, device, "")
	}()

	go h.writeLoop(ctx, c)

	limiter := rate.NewLimiter(rate.Limit(h.cfg.Limits.MessagesPerSecond), h.cfg.Limits.Burst)
	for {
		typ, data, err := conn.Read(ctx)
		if err != nil {
			h.log.Info("appareil déconnecté", "family", family, "device", device, "reason", websocket.CloseStatus(err))
			conn.Close(websocket.StatusNormalClosure, "")
			return
		}
		if !limiter.Allow() {
			conn.Close(websocket.StatusPolicyViolation, "trop de messages")
			return
		}
		if typ != websocket.MessageText {
			h.deliver(c, errorMessage("text_only"))
			continue
		}
		var msg Message
		if err := json.Unmarshal(data, &msg); err != nil {
			h.deliver(c, errorMessage("invalid_message"))
			continue
		}
		if msg.Type == "sync_devices" {
			h.syncDevices(c, msg.Payload)
			continue
		}
		if !relayedTypes[msg.Type] {
			h.deliver(c, errorMessage("invalid_message"))
			continue
		}
		if msg.To != "" && !validID(msg.To) {
			h.deliver(c, errorMessage("invalid_recipient"))
			continue
		}
		if msg.Type == "alert" {
			h.stats.Add(statAlert)
		}
		h.route(c, msg)
	}
}

func (h *Hub) writeLoop(ctx context.Context, c *client) {
	ticker := time.NewTicker(h.cfg.Limits.PingInterval)
	defer ticker.Stop()
	for {
		select {
		case <-ctx.Done():
			return
		case data := <-c.send:
			wctx, cancel := context.WithTimeout(ctx, h.cfg.Limits.WriteTimeout)
			err := c.conn.Write(wctx, websocket.MessageText, data)
			cancel()
			if err != nil {
				c.cancel()
				return
			}
		case <-ticker.C:
			pctx, cancel := context.WithTimeout(ctx, h.cfg.Limits.WriteTimeout)
			err := c.conn.Ping(pctx)
			cancel()
			if err != nil {
				c.cancel()
				return
			}
		}
	}
}
