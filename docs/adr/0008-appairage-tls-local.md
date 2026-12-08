# ADR 0008 — Appairage par QR code et TLS mutuel épinglé sur le Wi-Fi

- Statut : accepté
- Date : 2026-12-08

## Contexte

En phase 1, la signalisation locale n'était ni chiffrée ni authentifiée (ADR 0007) : un appareil du même Wi-Fi pouvait écouter la chambre ou s'interposer pendant la négociation WebRTC. Il faut que seuls les téléphones choisis par les parents puissent se connecter, sans compte, sans serveur et sans saisie compliquée.

## Options étudiées

| Option | Pour | Contre |
| --- | --- | --- |
| Code PIN à recopier | Simple | Faible entropie, attaque hors ligne sur l'échange ; saisie pénible |
| Canal maison (ECDH + signatures + AES-GCM) | Contrôle total | Cryptographie maison, à auditer |
| **TLS mutuel avec clés épinglées, échange de clés par QR code** | Protocole standard (TLS 1.3), clés du Keystore utilisables directement par la pile TLS d'Android | Clé Keystore à autoriser en condensat « NONE » |

## Décision

1. **Identité** : la clé ECDSA P-256 de l'appareil (ADR 0005), non exportable, sert aussi de clé TLS. Elle autorise le condensat `NONE` car Conscrypt signe lui-même le condensat calculé (sinon la poignée de main échoue). Nouvel alias `babyphone_device_key_v2`.
2. **QR code** (affiché 2 minutes par le téléphone bébé) : clé publique du bébé, adresse Wi-Fi, secret de 256 bits à usage unique, famille, adresse du NAS éventuelle. C'est le canal de confiance : il passe par la caméra, pas par le réseau.
3. **TLS mutuel** : chaque côté présente le certificat auto-signé de sa clé ; le parent n'accepte que la clé lue dans le QR code ; le bébé n'accepte que les clés des parents appairés, ou n'importe quelle clé pendant la fenêtre d'appairage (cette connexion ne peut alors qu'appairer).
4. **Preuve** : le parent envoie `HMAC-SHA256(secret, clé TLS du parent ‖ identifiants)`. Le secret ne circule jamais ; la preuve est liée à la clé présentée dans TLS, donc inutilisable par un intermédiaire qui substituerait sa clé.
5. **Clé de lien** : le bébé génère une clé AES-256 par parent, transmise dans le tunnel TLS et rangée dans l'Android Keystore des deux côtés (importée, plus jamais lisible par l'application). Elle protège les échanges via le NAS (ADR 0009).

## Conséquences

- Le risque accepté en phase 1 disparaît : un appareil du Wi-Fi sans QR code ne peut ni se connecter, ni écouter, ni s'interposer. L'empreinte DTLS de WebRTC voyage dans un canal authentifié.
- L'appairage exige que les deux téléphones soient sur le même Wi-Fi une fois. Ensuite, l'adresse du bébé est retrouvée par mDNS (identifiant annoncé, puis vérifié par TLS).
- Retirer un appareil efface sa clé de lien et le rend aussitôt incapable de se connecter (TLS refusé, NAS synchronisé).
- Réinstaller l'application change l'identité : il faut ré-appairer (comportement voulu).
