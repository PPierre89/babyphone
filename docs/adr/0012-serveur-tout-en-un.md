# ADR 0012 — Un seul conteneur sur le NAS

- Statut : accepté
- Date : 2026-12-11
- Complète : [ADR 0009](0009-acces-distant.md) (remplace Caddy et coturn)

## Contexte

Le déploiement comptait trois conteneurs (Caddy, signalisation, coturn), deux fichiers de configuration, un fichier `.env` à six variables dont deux secrets à générer en ligne de commande, et le port 80 à ouvrir. Sur un NAS grand public comme le Ugreen DXP4800 Plus (UGOS Pro), on installe en collant un fichier Compose dans l'interface web, sans SSH : chaque fichier annexe et chaque commande sont un obstacle. Par ailleurs, Caddy était limité à TLS 1.3, que les téléphones bébé sous Android 8 et 9 ne parlent pas.

## Décision

Le serveur Go fait tout, dans un seul conteneur :

1. **HTTPS** : certificat Let's Encrypt obtenu et renouvelé par `golang.org/x/crypto/acme/autocert`, défi TLS-ALPN-01 (seul le port 443 est ouvert, redirigé vers 8443 dans le conteneur, qui tourne sans privilège). TLS 1.2 minimum.
2. **Relais STUN/TURN** intégré (`pion/turn`) : mêmes identifiants temporaires que pour coturn, adresse publique suivie automatiquement (DNS du domaine, ou réponse de DuckDNS), 20 relais au plus.
3. **DNS dynamique** : mise à jour DuckDNS intégrée si un jeton est fourni.
4. **Secrets générés** au premier lancement et conservés dans le volume : code d'enrôlement (125 bits, alphabet de Crockford, saisie tolérante) affiché dans le journal, secret TURN jamais montré.
5. **Une seule valeur à renseigner** : `DOMAIN`. Les autres réglages restent disponibles en variables facultatives (proxy existant, coturn externe, enrôlement fermé).
6. **Image `edge`** publiée à chaque fusion sur `main`, en attendant la version 1.0 (tag `1` ensuite).

## Conséquences

- Installation : un projet Docker collé dans UGOS, trois redirections sur la box, un code à recopier sur le téléphone bébé.
- Le relais peut joindre les réseaux domestiques usuels (192.168.0.0/16, 10.0.0.0/8) : indispensable quand le parent est en 4G et que la box ne renvoie pas vers sa propre adresse publique. Les réseaux Docker (172.16.0.0/12), la boucle locale et les adresses spéciales restent interdits ; seuls les téléphones authentifiés de la famille obtiennent des identifiants. Un téléphone de la famille pourrait donc envoyer de l'UDP vers le réseau local : risque accepté, documenté dans `docs/securite.md`.
- Plus de HTTP/3 ni d'en-tête HSTS : sans objet pour des clients WebSocket.
- Un seul processus expose davantage de surface (TLS, TURN) qu'un proxy dédié : dépendances suivies par `govulncheck` et Dependabot ; le relais ne transporte que des paquets chiffrés de bout en bout.

## Complément (2026-12-12)

Quand un proxy inverse (Nginx Proxy Manager…) occupe déjà le port 443 de la box, `REVERSE_PROXY=true` désactive le certificat intégré : le proxy fournit le HTTPS et transmet les WebSockets au port 8080 du conteneur. Le relais 4G et la mise à jour DuckDNS restent assurés par le conteneur.
