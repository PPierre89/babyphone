# Sécurité : modèle de menace et audit (phase 6)

Ce document fait l'inventaire de ce qui protège la chambre, de ce qui a été vérifié, et de ce qui reste à surveiller. Il sert de grille pour l'audit externe recommandé avant une diffusion au-delà de la famille.

## Ce qu'on protège

| Bien | Sensibilité |
| --- | --- |
| Son et image de la chambre | Maximale |
| Alertes (heures de pleurs, rythme de sommeil), état (batterie, berceuse) | Élevée : révèle la vie du foyer |
| Commandes (veilleuse, berceuse, volume, sensibilité) | Élevée : un intrus pourrait déranger l'enfant |
| Identité des appareils, liste de la famille | Moyenne |

## Qui peut attaquer

| Attaquant | Capacités supposées |
| --- | --- |
| Voisin ou invité sur le Wi-Fi de la maison | Écoute et injecte du trafic local, se connecte au téléphone bébé, annonce de faux services mDNS |
| Opérateur réseau, Wi-Fi public, 4G | Observe et modifie le trafic entre les téléphones et le NAS |
| NAS compromis (faille Docker, mot de passe faible) | Contrôle total de la signalisation et du relais TURN |
| Personne ayant brièvement le téléphone parent en main | Peut tenter d'en extraire des secrets |
| Application malveillante sur un des téléphones | Sans privilège root |

Hors périmètre : téléphone rooté ou compromis au niveau du système, attaque physique sur le matériel sécurisé.

## Mesures et vérifications

| # | Menace | Mesure | Vérifié par |
| --- | --- | --- | --- |
| 1 | Un appareil du Wi-Fi écoute la chambre | TLS mutuel, seules les clés appairées sont acceptées (ADR 0008) | `LanSignalingTest` : téléphone non appairé refusé |
| 2 | Faux téléphone bébé (mDNS usurpé) | Clé du bébé épinglée à l'appairage ; l'annonce mDNS n'est qu'un indice d'adresse | `LanSignalingTest` : le parent refuse une autre clé |
| 3 | Interception pendant l'appairage | Clé du bébé lue dans le QR code ; preuve HMAC liée à la clé TLS du parent ; secret jamais transmis, usage unique, 2 minutes | `LinkKeysTest`, `PairingPayloadTest` |
| 4 | Substitution des clés DTLS (homme du milieu WebRTC) | Les SDP voyagent dans un canal authentifié : TLS épinglé en local, scellement AES-GCM via le NAS | `PayloadSealerTest` |
| 5 | Le NAS lit les alertes ou injecte des commandes | Scellement de bout en bout avec la clé de lien ; type, émetteur et destinataire authentifiés | `PayloadSealerTest` : altération, changement d'émetteur, de destinataire ou de type refusés |
| 6 | Rejeu d'un message (ex. « veilleuse allumée ») | Horodatage chiffré (±2 min) et mémoire des nonces | `PayloadSealerTest` |
| 7 | Usurpation d'un téléphone auprès du NAS | Défi signé par la clé Keystore ; le NAS ne stocke que des clés publiques | `TestUnknownDeviceAndWrongKey` |
| 8 | Création de famille par un inconnu | Code d'enrôlement (≥ 16 caractères, temps constant), débit limité, famille non réattribuable | `TestEnrollmentRefusals`, `TestEnrollmentClosedWithoutToken` |
| 9 | Parent retiré qui garde l'accès | Clé de lien effacée, TLS refusé, `sync_devices` : déconnexion immédiate au NAS | `TestOnlyOwnerCanSyncAndRemovedDeviceIsKicked` |
| 10 | Un parent modifie la liste de la famille | Seul le téléphone bébé propriétaire peut synchroniser | idem |
| 11 | Déni de service sur le serveur | Taille 64 Kio, 20 messages/s, 8 appareils, authentification en 10 s, file d'envoi bornée | `TestOversizedMessageClosesConnection`, `TestRateLimit`, `TestAuthTimeout` |
| 12 | Page web malveillante qui se connecte au NAS | En-tête `Origin` refusé | `TestRejectsBrowserOrigin` |
| 13 | Relais TURN détourné vers le NAS ou ses conteneurs | Identifiants temporaires réservés aux téléphones authentifiés ; boucle locale, réseaux Docker et adresses spéciales interdits ; 20 relais au plus | `TestPeerFilter`, `TestEmbeddedTURNAllocation` |
| 14 | Interception TLS par une autorité ajoutée sur le téléphone | `networkSecurityConfig` : autorités du système uniquement, aucun trafic en clair | revue de configuration |
| 15 | Extraction des clés depuis le téléphone | Clés d'appareil et de lien dans l'Android Keystore (StrongBox si présent), non exportables ; `allowBackup=false` | revue de code |
| 16 | Fuite de secrets dans les journaux | Secret d'appairage absent de `toString`, payloads jamais journalisés par le serveur, logs de debug retirés en release | `PairingPayloadTest`, revue |
| 17 | Commande hors bornes (volume, durée) | Valeurs validées et bornées par le téléphone bébé | revue de `applyCommand` |
| 18 | Enregistrement à l'insu | Aucun enregistrement du son ni de l'image ; caméra allumée seulement sur demande, signalée à l'écran du bébé | revue de code |
| 19 | Certificat du NAS intercepté ou expiré | Let's Encrypt automatique (TLS-ALPN-01), TLS 1.2 minimum ; la sécurité ne repose pas dessus (scellement) | revue de `public.go` |
| 20 | Code d'enrôlement deviné | 125 bits générés au premier lancement, temps constant, débit limité | `TestEnrollmentCodeFormat`, `TestEnrollmentRefusals` |
| 21 | Prise de contrôle de l'administration du NAS | Réseau local uniquement (vérifié par le serveur), HTTPS auto-signé, mot de passe haché (bcrypt) et limité en tentatives, cookie `__Host-` SameSite=Strict, jeton anti-CSRF, CSP sans script (ADR 0013) | `TestAdminRefusesOutsideLAN`, `TestAdminActionsNeedCSRF`, `TestAdminLoginRateLimit`, `TestAdminPasswordChange` |
| 22 | Téléphone bébé transformé en haut-parleur (bug ou parent compromis) | Haut-parleur coupé dans le module audio, ouvert seulement entre deux commandes `talk` d'un parent appairé, refermé à la fin de session, à la perte de liaison et au bout de 5 minutes ; micro du parent coupé hors appui (ADR 0014) | Revue de code, essai terrain |
| 22 | Téléphone parent volé ou douteux | Bloqué depuis l'administration du NAS (le téléphone bébé ne peut pas le réautoriser, même en le retirant puis en l'appairant de nouveau) ou retiré depuis le téléphone bébé. Le blocage vise l'accès par le NAS : sur le Wi-Fi de la maison, c'est le retrait qui coupe l'accès | `TestAdminBlocksAndDeletes`, `TestBlockSurvivesRepairing` |
| 23 | Chaîne d'approvisionnement | Actions épinglées par empreinte, `govulncheck`, Dependabot, APK signé, SBOM, attestations de provenance | CI |
| 24 | Prénom de l'enfant diffusé sur le Wi-Fi | Annonce mDNS sous un nom neutre ; le nom de la chambre ne circule qu'après la poignée de main TLS | revue de `BabyMonitorService.announce` |
| 25 | Rejeu d'un message après un redémarrage de l'application | Dernier horodatage accepté conservé par appareil ; tout message antérieur refusé | `PayloadSealerTest` |
| 26 | Administration atteinte au travers d'un proxy ou du proxy de ports de Docker | En-têtes de proxy et passerelle Docker refusés, en plus du contrôle d'adresse | `TestAdminRefusesProxiedAndDockerRelayed` |
| 27 | Mot de passe initial lu dans le journal du conteneur | Remplacement imposé avant toute autre page ; essais limités par adresse | `TestAdminRequiresInitialPasswordChange`, `TestAdminLoginLimitPerAddress` |
| 28 | Image de la chambre dans les captures d'écran ou l'aperçu des applications | Fenêtre et vidéo protégées (`FLAG_SECURE`) pendant l'affichage | revue de `BabyVideo` |
| 29 | Publication d'un APK signé sans validation | Jobs de signature et d'image dans l'environnement `release`, à approuver (réglage décrit dans `docs/RELEASING.md`) | revue de `release.yml` |
| 30 | Adresse Wi-Fi du téléphone bébé apprise par le NAS, ou adresse piégée envoyée au parent | Adresse et port envoyés dans l'état scellé, que le NAS ne lit pas ; le parent n'accepte qu'une adresse IPv4 privée, et la clé épinglée est vérifiée à la connexion | `LanAddressTest`, `LanSignalingTest`, `PayloadSealerTest` |
| 31 | Téléphone parent verrouillé pris par un tiers pendant une alerte | L'écran d'alerte ne montre que le nom de la chambre, son état et le niveau sonore, et n'offre que l'écoute, déjà possible depuis la notification ; vidéo, « Parler », journal et réglages demandent de déverrouiller ; tâche à part, non exportée, fermée à l'extinction de l'écran | revue de `AlertActivity` |

Résultat des tests automatisés au moment de l'audit : tous les tests Android (JVM) et Go passent, `go vet` et Android Lint sans erreur. Couverture Go : environ 69 % (le relais TURN est testé avec une vraie allocation).

## Risques résiduels

- **Métadonnées visibles par le NAS** : qui est connecté, quand, le type des messages (une alerte reste visible comme « alerte », pas son contenu ; le rythme des messages `level` révèle quand un parent regarde l'indicateur de bruit), le nombre d'alertes relayées par jour, la version de l'application de chaque téléphone (ADR 0016) et, depuis l'administration (ADR 0013), les noms donnés aux téléphones. Acceptable pour un NAS personnel.
- **Déni de service local** : un appareil du Wi-Fi peut saturer le port du téléphone bébé (6 connexions au plus, poignée de main limitée à 10 s). Le parent est alors alerté de la coupure.
- **Détection heuristique** (ADR 0010) : un babyphone n'est pas un dispositif médical ; l'application le rappelle et propose l'alerte « tout bruit ».
- **Téléphone parent perdu** : retirer ce téléphone depuis le téléphone bébé coupe immédiatement son accès (local et NAS).
- **Relais vers le réseau local** : pour que l'écoute en 4G fonctionne quelle que soit la box, le relais peut envoyer de l'UDP vers 192.168.0.0/16 et 10.0.0.0/8. Un téléphone appairé (et lui seul) pourrait s'en servir pour joindre un service UDP du réseau de la maison (ADR 0012).
- **Pas d'épinglage du certificat du NAS** : volontaire (ADR 0009) ; un attaquant capable d'émettre un certificat valide n'obtient que des métadonnées.

## À vérifier sur téléphones (non testable en CI)

- [ ] Poignée de main TLS avec la clé Keystore sur Android 8, 9, 10+ et sur un téléphone avec StrongBox.
- [ ] Refus effectif d'un téléphone non appairé (essai avec un troisième téléphone).
- [ ] QR code expiré ou déjà utilisé refusé.
- [ ] Retrait d'un parent : coupure immédiate en local et via le NAS.
- [ ] Caméra : allumée seulement quand un parent demande la vidéo, éteinte ensuite.
- [ ] Micro du parent : indicateur Android allumé seulement pendant « Parler ».

Protocole complet : [test-terrain.md](test-terrain.md).
