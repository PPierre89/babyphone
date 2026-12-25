# Protocole de signalisation

Deux chemins, mêmes messages :

- **Wi-Fi de la maison** : le téléphone parent se connecte directement au téléphone bébé (TLS mutuel, clés épinglées à l'appairage). Le NAS n'intervient pas.
- **À distance** : les deux téléphones se connectent au NAS (`wss://<domaine>/ws`), qui relaie des messages scellés de bout en bout.

Le son et l'image passent ensuite en WebRTC (DTLS-SRTP), directement entre les téléphones ou par le relais TURN du NAS.

## Enveloppe

Tous les messages sont des objets JSON :

```json
{ "type": "offer", "to": "parent_pierre", "from": "bebe_chambre", "payload": { } }
```

| Champ | Rôle |
| --- | --- |
| `type` | Type du message (voir ci-dessous). |
| `to` | Appareil destinataire dans la même famille. Absent = toute la famille sauf l'émetteur. |
| `from` | Toujours renseigné par le serveur (ou par la connexion TLS en local) ; la valeur envoyée est ignorée. |
| `payload` | Contenu. Via le NAS : `{"sealed": "<base64url>"}`, illisible pour le serveur. |

Identifiants (famille, appareil) : 8 à 64 caractères parmi `A-Z a-z 0-9 _ -`. Les téléphones utilisent 128 bits aléatoires en hexadécimal.

## Messages entre téléphones

| Type | Sens | Contenu |
| --- | --- | --- |
| `offer` / `answer` | parent → bébé / bébé → parent | Description de session WebRTC : `{"sdp": "…"}`. |
| `ice` | les deux | Candidat ICE : `{"sdpMid", "sdpMLineIndex", "candidate"}`. |
| `hangup` | les deux | Fin de la session audio/vidéo ; la liaison (veille) reste ouverte. Du bébé vers le parent : la session n'a pas pu s'établir (réponse impossible, micro indisponible), le parent en relance une. |
| `status` | bébé → parents | À la connexion, toutes les 30 s et à chaque changement : `battery`, `charging`, `listeners`, `lullaby`, `lullabyLeftMs` (temps restant ; `lullabyEndsAtMillis`, sur l'horloge du bébé, reste envoyé pour les parents plus anciens), `volume` (volume du téléphone bébé, 0 à 1 ; absent des versions qui ne savent pas le régler à distance), `nightLight`, `screenVisible`, `detectionPaused`, `micLost`, `sensitivity`, `camera`, `motion`, `motionSensitivity`, `lightLux` (si capteur), `temperatureC` (si capteur), `name` (nom du téléphone bébé : un renommage s'affiche aussitôt chez les parents), `lan` (`IP:port` du serveur Wi-Fi du bébé, adresse privée : un parent passé par le NAS retrouve ainsi le Wi-Fi). `detectionPaused` : aucune alerte de pleurs ne peut arriver (un parent parle, une berceuse trop forte couvre les pleurs, ou `micLost`) ; `micLost` : le micro ne donne plus aucun son depuis 20 s (appel, autre application) ; `lullaby` seul ne suspend pas la détection. |
| `alert` | bébé → parents | `{"kind": "cry" \| "noise" \| "motion", "levelDbfs", "at"}` (millisecondes Unix, horloge du bébé : sert à reconnaître une alerte reçue deux fois, le parent affiche et note l'heure de réception ; pour `motion`, `levelDbfs` porte la part de l'image qui a bougé, en %). |
| `command` | parent → bébé | `{"action": "lullaby", "scape", "minutes", "volume"}` (`scape` absent ou inconnu : arrêt ; `volume` : niveau du son lui-même, 1 par défaut, envoyé seulement aux téléphones bébé qui ne connaissent pas l'action suivante), `{"action": "volume", "volume"}` (volume du téléphone bébé, 0 à 1, pour les berceuses et la voix des parents ; le bébé répond par un `status` avec le volume réellement appliqué), `{"action": "nightlight", "on", "color", "brightness"}`, `{"action": "sensitivity", "level"}`, `{"action": "talk", "on"}` (le parent parle : le bébé n'ouvre son haut-parleur que pendant ce temps) ou `{"action": "levels", "on"}` (le parent affiche l'indicateur de bruit ; envoyé à chaque connexion, le bébé y répond par un `status`) ou `{"action": "motion", "on", "level"}` (détection de mouvement et sa sensibilité) ou `{"action": "name", "name"}` (nom du parent, à chaque connexion et à chaque changement ; le bébé met à jour sa liste des parents). Le bébé valide et borne chaque valeur (nom : 40 caractères, sans caractères de contrôle). |
| `level` | bébé → parent | `{"db", "threshold"}` : niveau sonore de la chambre (dBFS) et seuil d'alerte, toutes les 400 ms, seulement vers les parents qui ont demandé `levels`. |

Négociation : le parent envoie `offer` — audio en réception + émission (le micro du parent ne s'ouvre que pendant « Parler »), vidéo en réception s'il la demande. Le bébé répond avec son micro, et sa caméra si l'offre contient une ligne vidéo. Changer d'avis (activer la vidéo) = `hangup` puis nouvelle offre.

Liaison vivante : être connecté, ou « en ligne » sur le NAS, ne suffit pas. Le parent n'affiche la surveillance et n'envoie son `offer` qu'après un premier `status` valide, attendu 10 s au plus. Après 35 s sans message valide du téléphone bébé (un `status` manqué), il le redemande par `levels` ; après 45 s, il ferme la liaison et la refait.

Deux chemins : le parent essaie le Wi-Fi et, 3 s plus tard (aussitôt s'il n'est pas sur un Wi-Fi), le NAS ; le premier qui aboutit sert, l'autre est refermé. Passé par le NAS, il réessaie le Wi-Fi 3 s, 30 s et 2 min après, puis toutes les 5 min, et à chaque changement de Wi-Fi ; dès que le bébé y répond, il ferme la session (`hangup`) et continue par le Wi-Fi ([ADR 0019](../../docs/adr/0019-reconnexion.md)).

## Mode local (Wi-Fi)

- Découverte mDNS : service `_babyphone._tcp`, attribut TXT `id` = identifiant du téléphone bébé ; la dernière adresse connue est essayée d'abord. Le bébé reprend le même port d'une surveillance à l'autre s'il est libre.
- Transport : TLS 1.3 (1.2 sur Android 8-9) sur TCP. Chaque côté présente le certificat auto-signé de sa clé Keystore ; seules les clés échangées à l'appairage sont acceptées. Un message JSON par ligne (`\n`), 64 Kio maximum.
- `ping` toutes les 10 s dans chaque sens ; sans rien recevoir pendant 20 s, la liaison est fermée.
- Garde-fous : adresses privées uniquement, 6 connexions au plus, poignée de main TLS limitée à 10 s.

### Appairage

Le téléphone bébé affiche pendant 2 minutes un QR code :

```
babyphone://pair?v=2&fam=…&dev=…&name=…&key=<clé publique X.509>&lan=IP:port&sec=<secret 256 bits>&exp=…[&srv=wss://…]
```

1. Le parent ouvre une connexion TLS vers `lan`, en n'acceptant que la clé `key` du QR code. Pendant la fenêtre d'appairage, le bébé accepte une clé inconnue, mais cette connexion ne peut rien faire d'autre qu'appairer.
2. Parent → bébé `pair_request` : `{"deviceId", "name", "proof"}` avec
   `proof = HMAC-SHA256(sec, "babyphone-pair-v1" ‖ clé TLS du parent ‖ deviceId du parent ‖ deviceId du bébé)` (champs préfixés par leur longueur). Le secret ne circule jamais sur le réseau, et la preuve est liée à la clé présentée dans TLS.
3. Bébé → parent `pair_accept` : `{"familyId", "babyId", "babyName", "linkKey", "serverUrl"}` — `linkKey` : clé AES-256 propre au couple, rangée dans l'Android Keystore des deux côtés. Ou `pair_reject` : `{"reason"}`.
4. Le secret est à usage unique : la fenêtre se ferme au premier appairage réussi.

## Via le NAS

Connexion WebSocket : `wss://<domaine>/ws?family=<id>&device=<id>`. Une requête portant un en-tête `Origin` (page web) est refusée.

### Authentification

1. Serveur → appareil : `challenge` `{"nonce": "<256 bits base64url>"}`.
2. Appareil → serveur, dans les 10 s :
   - `auth` `{"signature", "app"}` (`app` facultatif : version de l'application, affichée dans l'administration) : signature ECDSA P-256 / SHA-256 (DER, base64url) de
     `"babyphone-auth-v1\n" + family + "\n" + device + "\n" + nonce` avec la clé Keystore de l'appareil ;
   - ou, pour créer la famille, `enroll` `{"token", "publicKey", "signature"}` : `token` = code d'enrôlement du NAS (généré au premier lancement et affiché dans son journal ; casse, espaces et tirets ignorés), `publicKey` = clé X.509 (base64url). Le premier appareil (le téléphone bébé) devient propriétaire de la famille.
3. Serveur → appareil : `welcome` `{"peers": ["id", …], "iceServers": [{"urls", "username", "credential"}]}` (relais STUN/TURN intégré au serveur, identifiants valables 24 h), ou `error` puis fermeture.

### Liste des appareils

Le téléphone bébé propriétaire envoie `sync_devices` `{"ownerName", "devices": [{"id", "publicKey", "name"}]}` à chaque connexion, après chaque appairage ou retrait, et quand il change de nom : c'est la liste exacte des parents autorisés. Un parent retiré est déconnecté sur-le-champ. Les noms (40 caractères au plus) ne servent qu'à l'administration du NAS.

L'administrateur du NAS peut en plus **bloquer** un appareil : il est déconnecté et refusé (`blocked`) tant qu'il n'est pas débloqué, quoi que déclare le téléphone bébé, y compris s'il retire l'appareil puis l'appaire de nouveau.

### QR code d'enrôlement

L'administration du NAS affiche `babyphone://enroll?v=1&srv=<domaine>&code=<code d'enrôlement>`, que le téléphone bébé lit pour remplir l'adresse et le code.

### Messages scellés

Le `payload` des messages relayés vaut `{"sealed": base64url(iv ‖ AES-256-GCM(linkKey, {"t": horodatage, "p": payload}))}`, avec pour données associées `"babyphone-seal-v1|" + type + "|" + émetteur + "|" + destinataire`. Le destinataire refuse un message altéré, rejoué (nonce déjà vu) ou daté de plus de 2 minutes. Les messages à plusieurs parents sont scellés une fois par destinataire. Un message authentique refusé pour sa date sert seulement à expliquer la panne au parent (« les deux téléphones ne sont pas à la même heure ») : il n'est jamais accepté, et l'écart mesuré ne corrige pas l'horloge.

### Messages du serveur

| Type | Quand |
| --- | --- |
| `challenge`, `welcome` | Authentification, voir ci-dessus. |
| `peer_joined` / `peer_left` | Un appareil de la famille se connecte ou se déconnecte (`from`). |
| `error` | `{"code": …}` : `unauthorized`, `unknown_device`, `blocked`, `enrollment_refused`, `family_exists`, `family_full`, `not_owner`, `peer_offline`, `invalid_message`, `invalid_recipient`, `text_only`. |

### Limites

| Limite | Valeur | Dépassement |
| --- | --- | --- |
| Taille d'un message | 64 Kio | fermeture 1009 |
| Débit | 20 messages/s, rafale de 40 | fermeture 1008 |
| Appareils par famille | 8 | `family_full` |
| Tentatives d'enrôlement (tout le serveur) | 1 toutes les 10 s, rafale de 5 | `enrollment_refused` |
| Reconnexion d'un même appareil | — | l'ancienne connexion est fermée |
