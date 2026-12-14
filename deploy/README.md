# Installer le serveur sur le NAS

Le NAS ne sert qu'à **écouter hors de la maison** (4G, travail, vacances). Sur le Wi-Fi de la maison, les téléphones se parlent directement et n'en ont pas besoin.

Tout tient dans **un seul conteneur**, sans fichier de configuration. Il obtient seul son certificat HTTPS, sert de relais pour la 4G, met à jour votre nom de domaine DuckDNS et crée son code d'enrôlement. Il ne voit jamais le son, l'image ni le contenu des messages : tout est chiffré de bout en bout par les téléphones.

Compter 15 minutes, une seule fois. Ensuite, une **interface d'administration** (réservée au Wi-Fi de la maison) permet de tout suivre et de tout gérer.

## 1. Un nom de domaine gratuit (DuckDNS)

Les téléphones doivent trouver la box depuis Internet, même si son adresse change.

1. Aller sur [duckdns.org](https://www.duckdns.org) et se connecter (compte Google, GitHub…).
2. Choisir un sous-domaine, par exemple `penpenic-bebe`, puis **add domain**. Le domaine est `penpenic-bebe.duckdns.org`.
3. Noter le **token** affiché en haut de la page : le conteneur s'en sert pour tenir l'adresse à jour.

Vous avez déjà un domaine ou le DDNS de UGOS Pro (*Panneau de configuration → Connexion de l'appareil → Accès à distance → DDNS*) ? Utilisez-le et laissez `DUCKDNS_TOKEN` vide.

## 2. Ouvrir trois ports sur la box

Dans l'interface de la box (menu *NAT/PAT*, *Redirection de ports* ou *Gestion des ports*), rediriger vers l'adresse IP du NAS :

| Port de la box | Protocole | Vers le NAS, port | Rôle |
| --- | --- | --- | --- |
| 443 | TCP | **8443** | HTTPS : connexion des téléphones et certificat Let's Encrypt |
| 3478 | UDP | 3478 | Relais 4G |
| 49160 à 49200 | UDP | 49160 à 49200 | Relais 4G |

Donner au NAS une adresse IP fixe sur la box (bail DHCP statique), sinon les redirections finiront par pointer dans le vide. Aucun port de l'interface UGOS n'est concerné : elle reste inaccessible depuis Internet.

Si la box ne sait pas rediriger le port 443 vers un autre port (8443) : dans le projet ci-dessous, remplacer `"8443:8443/tcp"` par `"443:8443/tcp"`, après avoir libéré le port 443 du NAS dans UGOS Pro.

**Deux routeurs à la suite** (par exemple une Freebox devant un routeur UniFi) : faire chaque redirection deux fois, sur la box vers l'adresse du routeur, puis sur le routeur vers l'adresse du NAS.

**Le port 443 sert déjà à Nginx Proxy Manager** (ou à un autre proxy inverse) : ne pas toucher à cette redirection et suivre la section [Derrière Nginx Proxy Manager](#derrière-nginx-proxy-manager-ou-un-autre-proxy-inverse). Seuls les deux ports UDP sont à ouvrir.

## 3. Créer le projet Docker sur le NAS (UGOS Pro)

1. **App Center** → installer **Docker** si ce n'est pas déjà fait.
2. Ouvrir **Docker** → **Projet** → **Créer**.
   - Nom du projet : `babyphone`.
   - Chemin de stockage : créer un dossier `babyphone` (dans le dossier partagé `docker`, par exemple).
   - Dans la zone de configuration Compose, coller le contenu de [`docker-compose.yml`](docker-compose.yml).
3. Dans le texte collé, remplacer **seulement deux valeurs** :
   - `DOMAIN` : votre domaine, par exemple `penpenic-bebe.duckdns.org` ;
   - `DUCKDNS_TOKEN` : le token DuckDNS (ou laisser `""`).
4. Valider : UGOS télécharge l'image (amd64, convient au DXP4800 Plus) et démarre le conteneur.

## 4. Récupérer le code d'enrôlement

Docker → **Conteneur** → `babyphone` → **Journal**. Au démarrage, le serveur affiche :

```
================================================================
 Babyphone : serveur prêt (version …)
 Adresse à saisir sur le téléphone bébé : penpenic-bebe.duckdns.org
 Code d'enrôlement                      : 7KQ4M-2XDPA-9FTHZ-W6CNB-R5EJ1
 Relais 4G : UDP 3478 et 49160-49200 à rediriger sur la box
 Administration (Wi-Fi de la maison uniquement) : https://<adresse IP du NAS>:8081
 Mot de passe initial de l'administration : 6HS1W-ZFE1W-G8M8Z-WP4N2
 Empreinte du certificat de l'administration :
   54:AF:62:D0:…
================================================================
```

Moins d'une minute plus tard, le journal doit aussi indiquer **« certificat HTTPS prêt »**. Vérification depuis un téléphone en 4G (Wi-Fi coupé) : ouvrir `https://penpenic-bebe.duckdns.org/healthz` dans le navigateur doit afficher `ok`.

Le code est conservé d'un redémarrage à l'autre. Ne le communiquez à personne : il permet de créer une famille sur votre NAS. Le journal affiche aussi l'adresse et le **mot de passe initial de l'administration** (étape suivante).

## 5. Ouvrir l'administration

Depuis un ordinateur ou un téléphone **connecté au Wi-Fi de la maison** : `https://<adresse IP du NAS>:8081` (par exemple `https://192.168.1.50:8081`).

1. Le navigateur prévient que la connexion n'est pas privée : le certificat est auto-signé, c'est normal. Pour être sûr que c'est bien votre NAS, comparez l'empreinte affichée par le navigateur (cadenas → certificat → empreinte SHA-256) avec celle du journal, puis choisissez *Continuer*.
2. Connectez-vous avec le mot de passe initial du journal. L'administration demande aussitôt de le **remplacer** : rien d'autre n'est accessible avant (il est lisible dans le journal du conteneur).

On y trouve :

- l'état du serveur : version (et mise à jour disponible), certificat HTTPS, adresse publique, relais 4G, téléphones connectés ;
- la page **Diagnostic** : nom de domaine, DNS, adresse publique, certificat, accès des téléphones, relais 4G (date de la dernière session : la preuve que les ports UDP sont bien redirigés), enrôlement, mot de passe, avec la marche à suivre pour chaque anomalie ;
- l'enrôlement : le code et son **QR code**, un bouton pour en créer un nouveau, et pour fermer l'enrôlement une fois vos téléphones bébé reliés ;
- les familles et leurs téléphones (noms donnés sur le téléphone bébé, version de l'application, dernière connexion), en ligne ou non, avec **Déconnecter**, **Bloquer** (le téléphone bébé ne peut pas réautoriser un appareil bloqué) et **Supprimer la famille** ;
- l'**activité des 7 derniers jours** : connexions, alertes relayées (leur nombre seulement, le contenu reste chiffré), sessions du relais 4G, refus ;
- le **journal** des connexions, refus et actions, conservé entre les redémarrages, filtrable et **téléchargeable en CSV**.

L'administration refuse toute connexion qui ne vient pas du réseau local, toute connexion relayée par un proxy (Nginx Proxy Manager…) et toute connexion dont Docker masque l'origine. **Ne redirigez jamais le port 8081 sur la box, et ne créez pas d'hôte vers ce port dans un proxy inverse.** Pour aller plus loin, publiez le port sur l'adresse locale du NAS seulement : dans `ports`, remplacez `"8081:8081/tcp"` par `"<adresse IP du NAS>:8081:8081/tcp"` (par exemple `"192.168.1.50:8081:8081/tcp"`). Mot de passe oublié : ajoutez `ADMIN_PASSWORD: "un nouveau mot de passe"` dans `environment` du projet, redémarrez, connectez-vous, puis retirez la ligne.

## 6. Relier les téléphones

1. **Téléphone bébé** : *Réglages → Accès à distance* → **Scanner le QR code du NAS**, en visant le QR code de l'administration (*Enrôlement → Afficher le code et le QR code*). À défaut, saisir l'adresse `penpenic-bebe.duckdns.org` et le code (majuscules, espaces et tirets indifférents), puis **Enregistrer**. L'état passe à « Connecté au NAS ».
2. **Téléphones parents** : les ré-appairer une fois, à la maison, par QR code. Ils reçoivent l'adresse du NAS, et le téléphone bébé les déclare lui-même au serveur.
3. Hors de la maison, **Écouter** et **Alertes seules** passent automatiquement par le NAS.

Un parent retiré sur le téléphone bébé perd aussitôt l'accès au NAS.

## Mettre à jour

L'image `:0` suit la dernière version publiée de la série 0 : chaque version est signée et attestée par la CI du dépôt, jamais du code en cours de développement. Pour figer une version, indiquer son numéro complet (`:0.4.0`) ; après la version 1.0, passer à `:1`. L'image `edge` (chaque fusion, non publiée en version) ne sert qu'aux essais.

Avant une mise à jour, vous pouvez vérifier que l'image vient bien de la CI du dépôt. Sur le site GitHub, l'onglet **Actions → Attestations** du dépôt liste les attestations de chaque version, avec l'empreinte `sha256` de l'image : elle doit correspondre à celle affichée par UGOS dans **Docker → Image**. Depuis un ordinateur équipé de l'outil `gh`, la même vérification tient en une commande : `gh attestation verify oci://ghcr.io/ppierre89/babyphone-signaling:0.4.0 --owner PPierre89`.

Pour appliquer une nouvelle version : dans **Docker → Projet → babyphone**, arrêter le projet, supprimer l'image `ghcr.io/ppierre89/babyphone-signaling` dans **Image**, puis redémarrer le projet (l'image la plus récente est retéléchargée). Les familles, le code et le certificat sont dans le volume `babyphone_data` : ils sont conservés.

## Derrière Nginx Proxy Manager (ou un autre proxy inverse)

Si le port 443 de la box aboutit déjà à Nginx Proxy Manager, c'est lui qui fournit le certificat. Le conteneur ne doit pas en demander (Let's Encrypt n'arrive pas jusqu'à lui et le journal répète « certificat HTTPS pas encore obtenu … no viable challenge type found »).

1. **Projet Docker du babyphone** (UGOS Pro : *Docker → Projet → babyphone → Modifier*) : dans `environment`, ajouter `REVERSE_PROXY: "true"` ; dans `ports`, supprimer la ligne `"8443:8443/tcp"`. Enregistrer et redéployer.
2. **Nginx Proxy Manager** → *Hosts → Proxy Hosts* → le domaine du babyphone :
   - *Details* : Scheme `http`, Forward Hostname `babyphone`, Forward Port `8080`, **Websockets Support activé** ;
   - *SSL* : certificat Let's Encrypt du domaine, *Force SSL* activé.

   `babyphone` n'est joignable par son nom que si Nginx Proxy Manager est dans le même réseau Docker que le conteneur. Sinon : ajouter `"8080:8080/tcp"` dans `ports` du projet babyphone et utiliser l'adresse IP du NAS comme Forward Hostname.
3. **Box** : la redirection 443 reste vers Nginx Proxy Manager ; seuls les ports UDP 3478 et 49160-49200 vont vers le NAS (voir l'étape 2).
4. **Vérifier** : `https://<votre domaine>/healthz` doit afficher `ok`, et l'administration doit indiquer « Certificat HTTPS : fourni par le proxy inverse ».

## En cas de problème

| Dans le journal ou sur le téléphone | Cause probable |
| --- | --- |
| « certificat HTTPS pas encore obtenu » | Le domaine ne pointe pas vers la box, ou le port 443 de la box n'est pas redirigé vers le port 8443 du NAS |
| « no viable challenge type found » | Un proxy inverse (Nginx Proxy Manager…) répond sur le port 443 : voir [Derrière Nginx Proxy Manager](#derrière-nginx-proxy-manager-ou-un-autre-proxy-inverse) |
| « TLS handshake error … unknown certificate » depuis une adresse du réseau local | Normal : c'est votre navigateur qui avertit sur l'administration (certificat auto-signé). Comparer l'empreinte avec celle du journal, puis continuer |
| « DuckDNS a refusé la mise à jour » | `DOMAIN` ou `DUCKDNS_TOKEN` mal recopié |
| « Refusé par le NAS (enrollment_refused) » sur le téléphone bébé | Code d'enrôlement mal recopié, ou enrôlement fermé dans l'administration |
| « Refusé par le NAS (blocked) » | Appareil bloqué dans l'administration du NAS |
| L'administration répond « réservée au réseau local » | Vous n'êtes pas sur le Wi-Fi de la maison (ou passez par un VPN) |
| L'écoute à distance démarre mais reste muette | Ports UDP 3478 et 49160-49200 non redirigés sur la box |
| Le projet ne démarre pas : port déjà utilisé | Un autre conteneur utilise 8443 ou 3478 : changer le premier nombre (côté NAS) dans `ports`, et la redirection de la box en conséquence |

## Sauvegarde

Rien d'indispensable : le volume `babyphone_data` contient les clés publiques et les noms des téléphones, les certificats, les secrets générés et le mot de passe (haché) de l'administration. Le perdre oblige seulement à réenrôler le téléphone bébé.

## Réglages avancés (facultatifs)

Variables d'environnement du conteneur, toutes facultatives à part `DOMAIN` :

| Variable | Rôle |
| --- | --- |
| `DOMAIN` | Nom public du NAS. Sans lui : HTTP simple sur le port 8080, à placer derrière votre propre proxy HTTPS |
| `REVERSE_PROXY=true` | Un proxy inverse (Nginx Proxy Manager…) fournit déjà le HTTPS : pas de certificat demandé, téléphones servis sur le port 8080 (voir plus haut) |
| `DUCKDNS_TOKEN` | Mise à jour automatique d'un domaine `.duckdns.org` |
| `PUBLIC_IP` | Adresse IPv4 publique fixe, si le domaine ne la donne pas |
| `ENROLLMENT_TOKEN` | Imposer son propre code (16 caractères au moins) plutôt que le code généré |
| `ENROLLMENT_CLOSED=true` | Fermer l'enrôlement à chaque démarrage (il se ferme aussi depuis l'administration) |
| `ADMIN_PASSWORD` | Remplacer le mot de passe de l'administration (12 caractères au moins), par exemple en cas d'oubli |
| `ADMIN_DISABLED=true` | Couper l'administration (et retirer le port 8081 de `ports`) |
| `RELAY_PORTS`, `TURN_PORT` | Autre plage pour le relais (à reporter dans `ports` et sur la box) |
| `TURN_DISABLED=true` | Pas de relais 4G (écoute à distance seulement si les réseaux le permettent) |
| `TURN_URLS`, `TURN_SECRET` | Utiliser un relais coturn externe à la place du relais intégré |
| `ACME_EMAIL` | Adresse de contact pour Let's Encrypt |
| `UPDATE_CHECK=false` | Ne pas vérifier chaque jour s'il existe une version plus récente (lecture de la dernière version publiée sur GitHub, sans envoyer de donnée) |

Sur un autre NAS ou un serveur Linux : copier `docker-compose.yml`, remplir `DOMAIN`, puis `docker compose up -d` et `docker compose logs babyphone`.

## Sécurité appliquée

| Mesure | Où |
| --- | --- |
| TLS 1.2 minimum (Android 8 et 9) ou 1.3, certificat Let's Encrypt renouvelé automatiquement | `server/signaling/public.go` |
| Seules `/ws` et `/healthz` existent, aucune interface d'administration | `server/signaling/main.go` |
| Authentification de chaque téléphone par signature d'un défi (clé du matériel sécurisé) | `server/signaling/hub.go` |
| Code d'enrôlement de 125 bits, comparé en temps constant, tentatives limitées en débit | `server/signaling/secrets.go`, `hub.go` |
| Contenu des messages scellé de bout en bout (AES-256-GCM), illisible pour le NAS | application Android |
| Relais : identifiants temporaires (24 h) réservés aux téléphones authentifiés, 20 relais au plus, interdit vers la boucle locale, les réseaux Docker du NAS et les adresses spéciales | `server/signaling/turnserver.go` |
| Conteneur en lecture seule (hors volume de données), sans capacités Linux, `no-new-privileges`, mémoire limitée | `docker-compose.yml` |
| Image distroless, utilisateur non root | `server/signaling/Dockerfile` |
| Administration : réseau local uniquement (vérifié par le serveur), HTTPS auto-signé à empreinte affichée, mot de passe haché (bcrypt), tentatives limitées, sessions `__Host-` (Secure, HttpOnly, SameSite=Strict), jeton anti-CSRF, aucune ligne de JavaScript (CSP stricte) | `server/signaling/admin.go` |

À faire côté NAS : mises à jour automatiques de UGOS Pro, et NAS dans un VLAN dédié si la box le permet.
