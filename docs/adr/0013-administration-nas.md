# ADR 0013 — Interface d'administration du NAS

- Statut : accepté
- Date : 2026-12-11

## Contexte

Une fois le conteneur installé, tout se faisait à l'aveugle : le code d'enrôlement se lisait dans le journal, l'état du certificat et du relais se devinait aux messages d'erreur, et rien ne permettait de voir les familles, de couper un appareil ou de fermer l'enrôlement sans modifier le projet Docker. Le serveur ne connaissait d'ailleurs que des identifiants aléatoires.

## Décision

1. **Interface web servie par le conteneur**, sur un port séparé (8081), jamais redirigé sur la box. Le serveur refuse lui-même toute requête dont l'adresse source n'est pas privée (défense en profondeur si le port était ouvert par erreur).
2. **HTTPS auto-signé** (ECDSA P-256, 10 ans, créé au premier lancement), dont l'empreinte SHA-256 est affichée dans le journal et dans l'interface : le mot de passe ne circule jamais en clair sur le Wi-Fi.
3. **Mot de passe** aléatoire au premier lancement (environ 100 bits), affiché dans le journal jusqu'à ce qu'il soit changé ; stocké haché (bcrypt). Tentatives limitées, sessions de 12 h en cookie `__Host-` (Secure, HttpOnly, SameSite=Strict), jeton anti-CSRF sur chaque action, changement de mot de passe qui ferme les autres sessions. `ADMIN_PASSWORD` permet de le réinitialiser.
4. **Pages rendues côté serveur, sans JavaScript** : une politique CSP `default-src 'none'` interdit tout script ; rafraîchissement automatique toutes les 30 s.
5. **Fonctions** : état du serveur ; enrôlement (code, QR code lisible par le téléphone bébé, nouveau code, ouverture et fermeture, état conservé) ; familles et appareils (noms, en ligne, déconnecter, bloquer, supprimer la famille) ; journal en mémoire des 200 derniers événements.
6. **Noms des appareils** : le téléphone bébé envoie au NAS son nom et ceux des parents appairés (`sync_devices`). Ce sont des métadonnées supplémentaires sur le NAS, sans rapport avec le contenu des échanges, qui reste scellé.
7. **Blocage** : une liste tenue par l'administrateur du NAS, que le téléphone bébé ne peut pas lever (il reste maître de la liste des parents autorisés, le NAS peut seulement en retirer).

## Conséquences

- Installation et suivi entièrement depuis un navigateur, sans SSH ni fichier à éditer.
- Un avertissement de certificat à accepter une fois par navigateur (certificat auto-signé sur une adresse IP locale).
- Surface d'attaque supplémentaire limitée au réseau local ; un appareil compromis du réseau local devrait encore deviner le mot de passe, à 5 essais par minute au plus.
- Le journal n'est pas conservé au redémarrage ; il ne contient jamais le contenu des messages.
