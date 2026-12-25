# Protocole de test sur téléphones (bêta)

À dérouler avec deux téléphones (idéalement un troisième pour les tests de sécurité) et, pour la partie à distance, le NAS installé. Cocher au fur et à mesure ; noter le modèle et la version d'Android de chaque téléphone.

Le protocole du jalon G1 (8 h d'écoute, latence au clap) reste valable : [phase-1-test.md](phase-1-test.md).

## 1. Installation et appairage

- [ ] Installer le même APK sur les deux téléphones. Téléphone bébé : rôle « Téléphone bébé », autoriser micro, caméra, notifications. Téléphone parent : rôle « Téléphone parent ».
- [ ] Bébé, **sans démarrer la surveillance** : « Ajouter un parent » : un QR code s'affiche avec un compte à rebours de 2 minutes. Refaire le test surveillance en cours (Réglages › Téléphones parents appairés › Ajouter un parent).
- [ ] Parent : scanner le QR code → « Appairé avec … » en moins de 5 s.
- [ ] Le nom du parent et une empreinte apparaissent dans « Téléphones parents appairés » côté bébé ; l'empreinte du bébé apparaît côté parent.
- [ ] Rescanner le même QR code : refusé (usage unique).
- [ ] Attendre l'expiration d'un nouveau QR code puis le scanner : refusé.
- [ ] Renommer la chambre (Réglages › Chambre) pendant qu'un parent écoute : le nouveau nom s'affiche sur le parent en quelques secondes. Renommer le parent (Réglages › Ce téléphone) : le nom suit dans la liste du bébé.
- [ ] Accès à distance, surveillance arrêtée : Réglages › Accès à distance › Enregistrer (ou scanner le QR code du NAS) → « Connecté au NAS : l'écoute à distance est prête. » ; avec une adresse fausse → « NAS injoignable » ou « Le NAS ne répond pas ».

## 2. Écoute et veille sur le Wi-Fi

- [ ] « Écouter » : le son arrive en moins de 3 s, chemin « Wi-Fi de la maison ».
- [ ] Redémarrer la box : l'écoute reprend seule (nouvelle adresse retrouvée par mDNS).
- [ ] « Alertes seules » : pas de son, statut « Alertes seules, prêt à alerter ». « Écouter maintenant » : le son arrive.
- [ ] Éteindre le Wi-Fi du téléphone bébé : alerte « injoignable » après 30 à 40 s.
- [ ] Box dont la découverte automatique est bloquée (réseau invité, « isolation ») ou mDNS coupé : arrêter puis relancer la surveillance, le parent retrouve le téléphone bébé.
- [ ] Appeler le téléphone bébé et décrocher : « Micro coupé » et une notification chez le parent en 20 à 30 s ; raccrocher : « Calme » revient seul.
- [ ] Même essai avec un dictaphone lancé sur le téléphone bébé.
- [ ] Android 14 ou plus récent : couper puis remettre le Wi-Fi du téléphone bébé 5 fois de suite pendant « Alertes seules ». L'application parent ne s'arrête jamais et retrouve la liaison.

## 3. Détection et alertes

Pour chaque réglage de sensibilité (faible, moyenne, élevée), téléphone bébé à 1,5 m de la source :

| Son joué (vidéo de pleurs, voix, porte, aspirateur) | Alerte attendue | Faible | Moyenne | Élevée |
| --- | --- | --- | --- | --- |
| Pleurs de nourrisson | « Pleurs » | | | |
| Conversation d'adultes | rien (filtre « Pleurs ») | | | |
| Porte qui claque | rien (filtre « Pleurs ») / « Bruit » (filtre « Tout bruit ») | | | |
| Aspirateur 10 s | « Bruit » | | | |

- [ ] Le bouton « Écouter » de la notification d'alerte lance le son en mode veille.
- [ ] Téléphone parent verrouillé, écran éteint, pleurs : l'écran d'alerte s'allume par-dessus le verrouillage. **Écouter la chambre** ouvre le son, **Couper l'alarme** la coupe aussitôt et rend l'écran de verrouillage.
- [ ] Même essai, sans toucher au téléphone : à l'alerte suivante, l'écran se rallume.
- [ ] Vidéo de pleurs en continu, **Reporter 10 min** depuis la notification, puis depuis l'écran d'alerte verrouillé, puis depuis l'application : l'alarme se tait aussitôt, le halo affiche encore « Pleurs », rien ne sonne pendant 10 minutes (écran éteint compris), puis l'alarme revient en moins de 40 s.
- [ ] Pendant un report, éteindre le téléphone bébé : « Injoignable » sonne quand même. L'autre téléphone parent, lui, sonne normalement pour les pleurs.
- [ ] Pendant un report, **Réactiver** : l'alerte suivante sonne.
- [ ] Depuis l'écran d'alerte, **Ouvrir l'application** : Android demande le code. Le bouton Retour ne donne accès à rien d'autre.
- [ ] Téléphone bébé éteint, parent verrouillé : « Injoignable » sonne toutes les 30 s environ. **J'ai vu** : plus rien pendant 10 minutes, puis un rappel. Téléphone bébé rallumé : la notification disparaît seule.
- [ ] Android 14 ou plus récent, affichage plein écran refusé : l'alerte sonne quand même, en notification.
- [ ] Une seule notification pour une crise de pleurs de 20 s (délai de garde de 30 s).
- [ ] Vidéo de pleurs quasi ininterrompus pendant 5 minutes : une alerte toutes les 30 s environ, jusqu'au bout.
- [ ] Notifications de Babyphone coupées dans Android (téléphone parent) : bandeau « Aucune alerte ne peut sonner », « Alertes seules » ne démarre pas, « Écouter » démarre. **Autoriser** rétablit tout.
- [ ] Batterie du téléphone bébé sous 15 % et débranché : notification « Batterie faible ».

## 4. Fonctions

- [ ] Vidéo : l'image arrive en moins de 3 s ; la caméra du bébé s'éteint quand la vidéo est coupée.
- [ ] Vidéo de nuit dans la chambre (lumière éteinte, veilleuse allumée) : noter la lisibilité.
- [ ] « Maintenir pour parler », en faisant glisser le pouce hors du bouton : la voix continue, la page ne défile pas.
- [ ] Mode nuit avec le thème Jour (en journée) : « Calme », le nom de la chambre et « Pleurs » se lisent sur l'écran noir.
- [ ] « Maintenir pour parler » : la voix sort sur le téléphone bébé, sans écho chez le parent ; l'indicateur micro d'Android s'éteint au relâchement.
- [ ] Veilleuse depuis le parent : s'allume si l'application est ouverte sur le téléphone bébé ; sinon le parent voit l'avertissement. Un appui sur l'écran du bébé l'éteint.
- [ ] Berceuse depuis le parent et depuis le bébé : démarre en douceur, minuterie respectée, fondu final.
- [ ] Écouter en entier chacune des six mélodies sur le haut-parleur du téléphone bébé : justesse, attaques douces, aucun craquement, même force d'une mélodie à l'autre.
- [ ] **Arrêter la berceuse** depuis le parent (bouton, puis notification) : le son s'éteint en 3 s, sans coupure nette. Même essai à distance, par le NAS.
- [ ] Volume du téléphone bébé réglé depuis le parent pendant une berceuse : le son suit le doigt, sans craquement. Avec les touches du téléphone bébé, le curseur du parent suit en une seconde environ.
- [ ] Passer d'une berceuse à une autre : la première s'éteint, la seconde monte, jamais les deux à la fois.
- [ ] Pendant qu'un parent parle : halo « En pause » chez les autres parents, jamais « Calme ».
- [ ] Chaque ambiance 10 minutes, volume habituel, chambre silencieuse : aucune alerte. Noter le modèle du téléphone bébé si une alerte arrive.
- [ ] Pendant une mélodie puis pendant un bruit rose, vidéo de pleurs à 1,5 m : alerte « Pleurs » en moins de 15 s.
- [ ] Berceuse lancée pendant la vidéo de pleurs : les alertes continuent.
- [ ] Pendant une mélodie : monter le volume depuis le parent, puis avec les touches du téléphone bébé, puis lancer « Écouter » sur le parent. Aucune fausse alerte.
- [ ] Bruit blanc au volume maximum : « En pause · berceuse trop forte » chez le parent en moins de 30 s ; volume baissé, « Calme » revient.

## 5. À distance (NAS)

- [ ] NAS installé selon `deploy/README.md` ; `https://<domaine>/healthz` répond `ok` en 4G.
- [ ] Administration `https://<IP du NAS>:8081` : empreinte du certificat identique à celle du journal, connexion avec le mot de passe initial, mot de passe changé.
- [ ] Administration depuis la 4G (port non redirigé) : inaccessible.
- [ ] Bébé : *Scanner le QR code du NAS* → « Connecté au NAS » ; la famille apparaît dans l'administration avec les noms.
- [ ] Administration : **Bloquer** le parent pendant une écoute à distance → coupure ; **Débloquer** → reprise.
- [ ] Ré-appairer le parent (pour qu'il reçoive l'adresse du NAS).
- [ ] Parent en 4G (Wi-Fi coupé) : « Écouter » → chemin « À distance… » en moins de 10 s ; noter si c'est direct ou via le relais.
- [ ] Pendant cette écoute, remettre le Wi-Fi de la maison sur le parent : le chemin redevient « Wi-Fi de la maison » en moins de 10 s, sans « Coupure » ni coupure comptée.
- [ ] Alerte reçue en 4G, en veille, écran éteint, 30 minutes après le début.
- [ ] Parent en 4G, éteindre le Wi-Fi du téléphone bébé : alerte « injoignable » en une minute environ.
- [ ] Parent en 4G, heure du téléphone parent décalée de 5 minutes à la main : jamais « Calme », bandeau « Les deux téléphones ne sont pas à la même heure », notification en une minute environ. Heure automatique remise : la liaison revient seule.
- [ ] Retirer le parent côté bébé : l'écoute à distance s'arrête immédiatement et ne reprend pas.

## 6. Sécurité

- [ ] Troisième téléphone avec l'application, rôle parent, non appairé : impossible d'écouter le bébé (rien ne s'affiche, aucune connexion acceptée).
- [ ] Bébé : « Retirer » un parent pendant qu'il écoute en Wi-Fi : coupure immédiate.
- [ ] Désinstaller puis réinstaller l'application parent : il faut ré-appairer.

## 7. Endurance

- [ ] Nuit complète en veille : batterie consommée par le téléphone parent ; aucune fausse alerte de coupure.
- [ ] Nuit complète en écoute continue (téléphone parent branché) : nombre de coupures, latence en fin de nuit.

Reporter les résultats dans une issue « Bêta – résultats » avec les modèles de téléphones.
