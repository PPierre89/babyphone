package main

import (
	"errors"
	"fmt"
	"log/slog"
	"math/rand/v2"
	"net"
	"sync"
	"sync/atomic"

	"github.com/pion/logging"
	"github.com/pion/turn/v4"
)

// maxAllocations borne le nombre de relais simultanés : une famille n'en utilise que quelques-uns.
const maxAllocations = 20

// startTURN démarre le relais STUN/TURN intégré (UDP), utilisé quand les deux téléphones ne peuvent pas
// se joindre directement (4G). Il ne voit que des paquets chiffrés (DTLS-SRTP).
// Identifiants : format « REST » (expiration:appareil, HMAC-SHA1 du secret), délivrés après authentification.
// onAllocate (facultatif) est appelé à chaque relais ouvert.
func startTURN(cfg Config, public *publicAddress, log *slog.Logger, onAllocate func()) (*turn.Server, *relayGenerator, error) {
	conn, err := net.ListenPacket("udp4", cfg.TURNListen)
	if err != nil {
		return nil, nil, err
	}
	generator := &relayGenerator{
		public:     public,
		minPort:    cfg.RelayMinPort,
		maxPort:    cfg.RelayMaxPort,
		limit:      maxAllocations,
		onAllocate: onAllocate,
	}
	factory := logging.NewDefaultLoggerFactory()
	factory.DefaultLogLevel = logging.LogLevelError
	server, err := turn.NewServer(turn.ServerConfig{
		Realm:       cfg.Domain,
		AuthHandler: turn.LongTermTURNRESTAuthHandler(cfg.TURNSecret, factory.NewLogger("turn")),
		PacketConnConfigs: []turn.PacketConnConfig{{
			PacketConn:            conn,
			RelayAddressGenerator: generator,
			PermissionHandler:     allowPeer,
		}},
		LoggerFactory: factory,
	})
	if err != nil {
		_ = conn.Close()
		return nil, nil, err
	}
	log.Info("relais TURN démarré", "udp", cfg.TURNListen, "relais", fmt.Sprintf("%d-%d", cfg.RelayMinPort, cfg.RelayMaxPort))
	return server, generator, nil
}

// allowPeer décide vers quelles adresses le relais accepte d'envoyer.
//
// Autorisé : Internet, et les réseaux domestiques usuels (192.168.0.0/16, 10.0.0.0/8) : quand le parent
// est en 4G, le relais doit pouvoir joindre le téléphone bébé sur le Wi-Fi de la maison, même si la box
// ne sait pas renvoyer vers sa propre adresse publique.
// Refusé : boucle locale, lien local, multicast, 172.16.0.0/12 (réseaux Docker du NAS), 100.64.0.0/10 (CGNAT)
// et adresses réservées. Seuls les téléphones authentifiés de la famille obtiennent des identifiants.
func allowPeer(_ net.Addr, ip net.IP) bool {
	ip4 := ip.To4()
	if ip4 == nil {
		return false // relais en IPv4 uniquement
	}
	if ip4.IsLoopback() || ip4.IsUnspecified() || ip4.IsMulticast() || ip4.IsLinkLocalUnicast() ||
		ip4.IsLinkLocalMulticast() || ip4.Equal(net.IPv4bcast) {
		return false
	}
	for _, blocked := range deniedPeers {
		if blocked.Contains(ip4) {
			return false
		}
	}
	return true
}

var deniedPeers = func() []*net.IPNet {
	var nets []*net.IPNet
	for _, cidr := range []string{"0.0.0.0/8", "100.64.0.0/10", "172.16.0.0/12", "192.0.0.0/24", "198.18.0.0/15", "240.0.0.0/4"} {
		_, n, _ := net.ParseCIDR(cidr)
		nets = append(nets, n)
	}
	return nets
}()

// relayGenerator ouvre les relais dans la plage de ports redirigée sur la box et annonce l'adresse
// publique courante (qui peut changer avec le DNS dynamique). Il limite le nombre de relais ouverts.
type relayGenerator struct {
	public           *publicAddress
	minPort, maxPort int
	limit            int32
	active           atomic.Int32
	// onAllocate est appelé à chaque relais ouvert (statistiques, journal) ; facultatif.
	onAllocate func()
}

var errNoPublicAddress = errors.New("adresse publique encore inconnue")

// Active renvoie le nombre de relais ouverts en ce moment.
func (g *relayGenerator) Active() int { return int(g.active.Load()) }

func (g *relayGenerator) Validate() error {
	if g.minPort <= 0 || g.maxPort < g.minPort {
		return errors.New("plage de ports du relais invalide")
	}
	return nil
}

func (g *relayGenerator) AllocatePacketConn(network string, _ int) (net.PacketConn, net.Addr, error) {
	ip := g.public.get()
	if ip == nil {
		return nil, nil, errNoPublicAddress
	}
	if g.active.Add(1) > g.limit {
		g.active.Add(-1)
		return nil, nil, errors.New("trop de relais ouverts")
	}
	span := g.maxPort - g.minPort + 1
	for try := 0; try < 2*span; try++ {
		port := g.minPort + rand.IntN(span) //nolint:gosec // choix de port, pas de la cryptographie
		conn, err := net.ListenPacket(network, fmt.Sprintf(":%d", port))
		if err != nil {
			continue
		}
		if g.onAllocate != nil {
			g.onAllocate()
		}
		return &countedConn{PacketConn: conn, release: func() { g.active.Add(-1) }}, &net.UDPAddr{IP: ip, Port: port}, nil
	}
	g.active.Add(-1)
	return nil, nil, errors.New("aucun port de relais libre")
}

func (g *relayGenerator) AllocateConn(string, int) (net.Conn, net.Addr, error) {
	return nil, nil, errors.New("relais TCP non pris en charge")
}

// countedConn libère sa place dans le quota à la fermeture du relais.
type countedConn struct {
	net.PacketConn
	once    sync.Once
	release func()
}

func (c *countedConn) Close() error {
	c.once.Do(c.release)
	return c.PacketConn.Close()
}
