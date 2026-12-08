# Déploiement sur le NAS

Le NAS n'est utile que pour **écouter hors de la maison** (4G, travail, vacances chez les grands-parents). Sur le Wi-Fi de la maison, les téléphones se parlent directement et n'ont pas besoin de lui.

Deux services dans Docker Compose : **Caddy** (seul exposé, TLS automatique) et **signalisation** (Go). Le relais **coturn** (profil `remote`) permet aux téléphones de se joindre depuis la 4G.

Le NAS ne voit jamais le son ni l'image, ni le contenu des messages (alertes, état, commandes) : tout est chiffré de bout en bout par les téléphones. Il connaît seulement les clés publiques des téléphones de la famille, pour les authentifier.

## Prérequis

- Un NAS capable de faire tourner Docker Compose (Synology Container Manager, QNAP Container Station, ou Docker installé à la main).
- Un nom de domaine (ou sous-domaine) pointant vers l'IP publique de la box. Un DNS dynamique fait l'affaire.
- Sur la box, redirection vers le NAS des ports **80/tcp** et **443/tcp+udp**, et pour le relais **3478/udp** et **49160-49200/udp**.

## Installation

Récupérer le paquet `babyphone-deploy-X.Y.Z.tar.gz` de la [dernière release](https://github.com/PPierre89/babyphone/releases) (ou ce dossier du dépôt), puis :

```bash
tar -xzf babyphone-deploy-X.Y.Z.tar.gz && cd deploy
cp .env.example .env
openssl rand -base64 24    # → ENROLLMENT_TOKEN
openssl rand -base64 32    # → TURN_SECRET
# Renseigner aussi SIGNALING_DOMAIN, ACME_EMAIL, TURN_URLS et PUBLIC_IP
chmod 600 .env

docker compose --env-file .env --profile remote pull     # image publiée, amd64 ou arm64 selon le NAS
docker compose --env-file .env --profile remote up -d
docker compose ps                         # tous les services doivent être "healthy" ou "running"
curl https://<SIGNALING_DOMAIN>/healthz   # doit répondre "ok"
```

Sans release publiée, ou pour tester une modification locale : ajouter `--build` à `up -d` pour compiler l'image sur le NAS.

## Relier les téléphones

1. Sur le **téléphone bébé** : *Réglages → Accès à distance*, saisir `wss://<SIGNALING_DOMAIN>` et le code `ENROLLMENT_TOKEN`. L'état passe à « Connecté au NAS » : la famille est créée et le code n'est plus jamais demandé.
2. Appairer (ou ré-appairer) les **téléphones parents** par QR code, à la maison : ils reçoivent l'adresse du NAS, et le téléphone bébé les déclare lui-même auprès du NAS.
3. Un parent retiré sur le téléphone bébé perd aussitôt l'accès au NAS.

Le code d'enrôlement ne sert qu'à créer une famille. Une fois vos téléphones bébé enrôlés, vous pouvez le remplacer par une nouvelle valeur aléatoire pour fermer l'enrôlement.

## Mettre à jour

Changer `SIGNALING_VERSION` dans `.env`, puis `pull` et `up -d` (détails dans [docs/RELEASING.md](../docs/RELEASING.md#procédure)). La version effectivement lancée apparaît dans `docker compose logs signaling`. Le volume `signaling_data` (liste des familles) est conservé.

## Sauvegarde

Seul le volume `signaling_data` contient un état (familles et clés publiques, aucun secret). Le perdre oblige seulement à ressaisir le code d'enrôlement sur le téléphone bébé. Le fichier `.env`, lui, contient des secrets : sauvegarde chiffrée, hors du NAS.

## Sécurité appliquée

| Mesure | Où |
| --- | --- |
| TLS 1.3 uniquement, HSTS, certificat Let's Encrypt renouvelé automatiquement | `caddy/Caddyfile` |
| Seules `/ws` et `/healthz` publiées, administration Caddy désactivée | `caddy/Caddyfile` |
| Authentification de chaque téléphone par signature d'un défi (clé du matériel sécurisé du téléphone) | `server/signaling/hub.go` |
| Enrôlement limité en débit, code comparé en temps constant | `server/signaling/hub.go` |
| Contenu des messages scellé de bout en bout (AES-256-GCM), illisible pour le NAS | application Android |
| Signalisation sur un réseau interne sans accès Internet sortant | `docker-compose.yml` |
| Conteneurs en lecture seule (hors volume de données), sans capacités Linux, `no-new-privileges`, mémoire limitée | `docker-compose.yml` |
| Image de signalisation distroless, utilisateur non root | `server/signaling/Dockerfile` |
| TURN : identifiants temporaires (24 h), relais interdit vers les adresses privées, quotas | `coturn/turnserver.conf` |

À faire côté NAS : mises à jour automatiques du système, NAS dans un VLAN dédié si la box le permet.
