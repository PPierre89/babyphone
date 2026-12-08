# ADR 0009 — Accès à distance : authentification par défi, messages scellés, pas de ntfy

- Statut : accepté
- Date : 2026-12-08
- Remplace : [ADR 0004](0004-notifications-ntfy.md)

## Contexte

Hors de la maison, les téléphones passent par le NAS. Le NAS est exposé sur Internet : il peut être compromis, et le réseau entre lui et les téléphones n'est pas sûr. Il doit pouvoir authentifier les téléphones sans détenir de secret qui permette d'écouter la chambre.

L'ADR 0004 prévoyait ntfy pour les alertes. Or le téléphone parent en veille maintient déjà une connexion authentifiée (au téléphone bébé ou au NAS) : c'est elle qui porte les alertes, avec la même latence qu'une notification poussée et sans service supplémentaire exposé.

## Décision

1. **Authentification** : le serveur envoie un défi aléatoire ; le téléphone le signe avec sa clé Keystore. Le serveur ne stocke que des clés publiques.
2. **Enrôlement** : le téléphone bébé crée sa famille une seule fois avec le code `ENROLLMENT_TOKEN` du NAS (comparé en temps constant, tentatives limitées). Il en devient propriétaire et déclare lui-même la liste exacte des parents appairés (`sync_devices`). Les parents n'ont rien à saisir.
3. **Messages scellés de bout en bout** : le contenu de chaque message relayé (SDP, candidats ICE, alertes, état, commandes) est chiffré en AES-256-GCM avec la clé de lien du couple bébé/parent (ADR 0008). Données associées : type, émetteur, destinataire ; horodatage et mémoire des nonces contre le rejeu. Le NAS ne voit que des types et des identifiants.
4. **TURN** : coturn avec identifiants temporaires calculés par la signalisation (HMAC du secret partagé, 24 h), relais interdit vers les adresses privées. Aucun serveur STUN public : sans le profil `remote`, seule l'écoute en Wi-Fi fonctionne.
5. **ntfy est retiré** du déploiement.

## Conséquences

- Un NAS compromis peut couper le service ou observer qui se connecte et quand, mais ne peut ni écouter, ni voir, ni lire une alerte, ni injecter une commande (pas de clé de lien), ni se faire passer pour un téléphone (pas de clé privée).
- Le certificat du NAS n'a pas besoin d'être épinglé : la sécurité ne repose pas sur lui. Les autorités ajoutées par l'utilisateur restent refusées.
- Les alertes à distance exigent que le service de veille du parent tourne (notification permanente discrète), comme le ferait l'application ntfy.
- Perdre la base du NAS (`families.json`) oblige seulement à ressaisir le code d'enrôlement sur le téléphone bébé.
