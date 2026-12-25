# Babyphone

[![Android](https://github.com/PPierre89/babyphone/actions/workflows/android.yml/badge.svg)](https://github.com/PPierre89/babyphone/actions/workflows/android.yml)
[![Serveur](https://github.com/PPierre89/babyphone/actions/workflows/server.yml/badge.svg)](https://github.com/PPierre89/babyphone/actions/workflows/server.yml)
[![Release](https://img.shields.io/github/v/release/PPierre89/babyphone?include_prereleases&label=version)](https://github.com/PPierre89/babyphone/releases)

Application babyphone pour Android : un vieux téléphone posé dans la chambre écoute le bébé, le téléphone des parents reçoit les alertes et permet d'écouter. Le serveur est auto-hébergé sur un NAS et ne voit jamais le son ni l'image.

## Principes

- **Audio d'abord** : détection des pleurs sur le téléphone bébé, vidéo uniquement à la demande.
- **Chiffrement de bout en bout** : WebRTC (DTLS-SRTP) entre les téléphones, signalisation en TLS mutuel sur le Wi-Fi et scellée (AES-256-GCM) via le NAS, qui relaie sans pouvoir lire.
- **Seuls les téléphones appairés par QR code** peuvent écouter ; clés dans le matériel sécurisé du téléphone.
- **Fonctionne sans le NAS en local** : sur le même Wi-Fi, les téléphones se parlent directement.
- **Aucune dépendance Google** : APK hors Play Store, pas de Firebase, pas de STUN public.
- **Rien n'est enregistré**.

## Fonctions

| | |
| --- | --- |
| Écoute en direct, écran éteint, reconnexion automatique | Alertes seules, très économe : son à la demande |
| Détection des pleurs (distinguée des autres bruits), sensibilité réglable | Alerte si le téléphone bébé est injoignable ou sa batterie faible |
| Vidéo à la demande | Parler au bébé (appui maintenu) |
| Veilleuse pilotable à distance | Berceuses à la harpe, au piano et au vibraphone, bruits blanc, rose, brun, vagues, cœur, avec minuterie ; volume réglable depuis le téléphone parent |
| Indicateur de bruit en direct, seuil adapté au bruit de fond | Détection de mouvement par la caméra (analysée sur le téléphone bébé) |
| Journal de la nuit : réveils, activité, plus long calme, partage | Luminosité (et température si capteur) de la chambre |
| Écoute renforcée, mode nuit, photo, image dans l'image | Plusieurs parents, plusieurs chambres |
| Écoute hors de la maison via le NAS (relais TURN) | Administration web du NAS : diagnostic, appareils, statistiques, journal |

## État

Toutes les fonctions de la V1 sont développées et testées automatiquement ; reste la bêta sur téléphones réels avant la version 1.0 : [docs/test-terrain.md](docs/test-terrain.md).

| Phase | Contenu | État |
| --- | --- | --- |
| 0 | Socle : dépôt, CI, ADR, NAS | fait |
| 1 | Audio WebRTC en local | fait, à valider sur téléphones (jalon G1) |
| 2 | Appairage QR et sécurité (TLS mutuel, clés de lien) | fait |
| 3 | Détection des pleurs et alertes, mode veille | fait |
| 4 | Accès à distance (authentification par défi, scellement, TURN) | fait |
| 5 | V1 : vidéo, talk-back, veilleuse, berceuses | fait |
| 6 | Audit de sécurité ([docs/securite.md](docs/securite.md)) | fait ; bêta sur téléphones à mener |

Guide d'utilisation : [docs/guide-utilisateur.md](docs/guide-utilisateur.md).

## Structure

```
android/                 Application Android (Kotlin, Jetpack Compose)
├── app/                 Point d'entrée, thème, choix du rôle
├── core/crypto/         Clé d'appareil et clés de lien (Android Keystore), preuve d'appairage, AES-GCM
├── core/data/           Appairages et réglages (DataStore, jamais sauvegardés dans le cloud)
├── core/detection/      Détection des pleurs : niveau sonore puis hauteur de la voix
├── core/media/          WebRTC audio/vidéo, talk-back, caméra, berceuses et bruits apaisants
├── core/network/        Messages, TLS épinglé sur le Wi-Fi (mDNS), client NAS, scellement des messages
├── feature/pairing/     QR code d'appairage : format, affichage, lecture
├── feature/baby/        Service de la chambre : diffusion, détection, appairage, veilleuse, berceuses
└── feature/parent/      Service d'écoute et de veille, alertes, vidéo, « parler »
server/signaling/        Serveur de signalisation (Go), voir PROTOCOL.md
deploy/                  Le conteneur du NAS (signalisation, HTTPS, relais 4G, administration web) et son guide d'installation
docs/adr/                Décisions d'architecture
```

## Installer

Télécharger la dernière version sur la page [Releases](https://github.com/PPierre89/babyphone/releases) :

- `babyphone-X.Y.Z.apk` sur les deux téléphones (autoriser l'installation depuis cette source) ;
- sur le NAS (facultatif, pour écouter hors de la maison) : un seul conteneur à coller dans Docker, guide pas à pas pour UGOS Pro dans [deploy/README.md](deploy/README.md).

Une version est publiée automatiquement à chaque fusion d'une nouveauté ou d'un correctif ; la version installée s'affiche en haut de l'application. Chaque release est signée et accompagnée d'empreintes et d'attestations de provenance : voir [SECURITY.md](SECURITY.md#vérifier-ce-que-vous-installez).

## Développer

### Application Android

Prérequis : JDK 17 ou plus, SDK Android (plateforme 36).

```bash
cd android
./gradlew testDebugUnitTest assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

L'APK de debug de chaque build est aussi téléchargeable dans l'onglet *Actions* de GitHub. Un build local porte la version `0.0.0-dev`.

### Serveur de signalisation

```bash
cd server/signaling
go test -race ./...
DATA_DIR=/tmp/babyphone go run .   # HTTP sur :8080, code d'enrôlement affiché au démarrage
```

### Sur le NAS

Voir [deploy/README.md](deploy/README.md).

## Documentation

| Document | Contenu |
| --- | --- |
| [CONTRIBUTING.md](CONTRIBUTING.md) | Branches, titres de PR, vérifications locales, ce que fait la CI |
| [docs/RELEASING.md](docs/RELEASING.md) | Publier une version, clé de signature, mise à jour du NAS |
| [SECURITY.md](SECURITY.md) | Signaler une faille, vérifier une release, limites connues |
| [deploy/README.md](deploy/README.md) | Installer et mettre à jour le NAS |
| [server/signaling/PROTOCOL.md](server/signaling/PROTOCOL.md) | Protocole de signalisation (NAS et Wi-Fi local) |
| [docs/phase-1-test.md](docs/phase-1-test.md) | Tester l'écoute : latence, 8 h, coupures |
| [docs/design/](docs/design/) | Charte graphique : lune-berceau, thèmes Nuit et Jour, halo, composants |
| [docs/adr/](docs/adr/) | Décisions d'architecture |

## Versions

Une seule version pour l'app, le serveur et le déploiement, au format `X.Y.Z`, fixée par le tag git (ADR 0006). Les notes de chaque version sont sur la page [Releases](https://github.com/PPierre89/babyphone/releases).

## Sécurité

Modèle de menace, mesures et résultats de l'audit : [docs/securite.md](docs/securite.md). En résumé :

- Appairage par QR code (secret à usage unique, 2 minutes) ; TLS mutuel avec clés épinglées sur le Wi-Fi.
- Messages relayés par le NAS scellés de bout en bout (AES-256-GCM, anti-rejeu) ; le NAS ne peut ni écouter, ni lire une alerte, ni envoyer une commande.
- Authentification des téléphones auprès du NAS par signature d'un défi ; enrôlement par code, limité en débit.
- Aucun trafic en clair, autorités de certification ajoutées par l'utilisateur refusées, aucune sauvegarde cloud.
- Clés d'appareil et de lien non exportables dans le Keystore (StrongBox si disponible).
- Serveur : émetteur imposé, limites de taille et de débit, refus des connexions venant d'un navigateur.
- Conteneurs en lecture seule, non root, sans capacités, sur un réseau interne.
- CI : lint, tests, `govulncheck`, actions épinglées par empreinte, Dependabot.
- Releases : APK signé (schéma v3), image avec SBOM, empreintes SHA-256 et attestations de provenance.

## Décisions d'architecture

- [0001 — Un seul dépôt](docs/adr/0001-monorepo.md)
- [0002 — WebRTC avec chiffrement de bout en bout](docs/adr/0002-webrtc-chiffrement-bout-en-bout.md)
- [0003 — Signalisation en Go](docs/adr/0003-signalisation-go.md)
- [0004 — Notifications avec ntfy](docs/adr/0004-notifications-ntfy.md) (remplacé par 0009)
- [0005 — Clé d'appareil ECDSA P-256](docs/adr/0005-cle-appareil-ecdsa-p256.md)
- [0006 — Une seule version issue du tag git](docs/adr/0006-versioning.md)
- [0007 — Signalisation directe sur le Wi-Fi](docs/adr/0007-signalisation-locale.md)
- [0008 — Appairage par QR code et TLS mutuel](docs/adr/0008-appairage-tls-local.md)
- [0009 — Accès à distance : défi signé, messages scellés, sans ntfy](docs/adr/0009-acces-distant.md)
- [0010 — Détection des pleurs par analyse de hauteur](docs/adr/0010-detection-pleurs.md)
- [0011 — Vidéo, talk-back, veilleuse, berceuses](docs/adr/0011-fonctions-v1.md)
- [0012 — Un seul conteneur sur le NAS](docs/adr/0012-serveur-tout-en-un.md)
- [0013 — Interface d'administration du NAS](docs/adr/0013-administration-nas.md)
- [0014 — Seuil adaptatif, indicateur de bruit, anti-écho et écran du téléphone bébé](docs/adr/0014-detection-adaptative-echo-veille.md)
- [0015 — Versions publiées automatiquement à chaque fusion](docs/adr/0015-versions-automatiques.md)
- [0016 — Fonctions alignées sur la concurrence](docs/adr/0016-parite-concurrence.md)
- [0017 — Charte graphique « lune-berceau »](docs/adr/0017-charte-graphique.md)
- [0018 — Détecter les pleurs pendant une berceuse](docs/adr/0018-detection-pendant-berceuse.md)
- [0019 — Retrouver le téléphone bébé, et dire quand il se tait](docs/adr/0019-reconnexion.md)
- [0020 — De vraies berceuses, un seul volume, et des alertes qu'on peut reporter](docs/adr/0020-berceuses-volume-report.md)
