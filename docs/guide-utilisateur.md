# Guide d'utilisation

## Ce qu'il faut

- Deux téléphones Android 8 ou plus récents : un pour la chambre (un ancien téléphone fait très bien l'affaire), un pour vous.
- Le Wi-Fi de la maison.
- Facultatif : un NAS pour écouter hors de la maison ([deploy/README.md](../deploy/README.md)).

## Installer

1. Télécharger `babyphone-X.Y.Z.apk` depuis la page *Releases* sur les deux téléphones et l'installer (autoriser l'installation depuis le navigateur ou le gestionnaire de fichiers).
2. Au premier lancement, choisir le rôle : **Téléphone bébé** ou **Téléphone parent**.

## Préparer le téléphone bébé

1. Le brancher, le poser à plus d'un mètre du lit, micro tourné vers l'enfant. Pour la vidéo, viser le lit.
2. Toucher **Démarrer la surveillance** et accepter le micro (indispensable), la caméra (facultative) et les notifications.
3. Une notification discrète « Babyphone actif » reste affichée : c'est normal, elle garantit qu'Android ne coupe pas la surveillance.
4. Dans les réglages du téléphone, désactiver l'optimisation de batterie pour Babyphone si votre marque de téléphone est réputée agressive (Xiaomi, Huawei, Samsung…).

## Appairer votre téléphone

Les deux téléphones doivent être sur le même Wi-Fi, une seule fois.

1. Téléphone bébé : **Ajouter un parent** (sur l'accueil tant qu'aucun parent n'est appairé, sinon dans **Réglages** › *Téléphones parents appairés*). Inutile de démarrer la surveillance. Un QR code s'affiche pendant 2 minutes.
2. Téléphone parent : **Appairer un téléphone bébé**, puis viser le QR code.
3. « Appairé » s'affiche des deux côtés. Recommencer pour chaque parent (un QR code par téléphone).

Seuls les téléphones appairés peuvent écouter. Pour retirer un téléphone (perdu, vendu) : téléphone bébé → **Réglages** (icône en haut à droite) → *Téléphones parents appairés* → **Retirer**. Il perd l'accès immédiatement.

Les noms se règlent dans **Réglages** de chaque téléphone (*Chambre* côté bébé, *Ce téléphone* côté parent) et passent d'un téléphone à l'autre : aussitôt pendant une écoute, sinon à la suivante.

## Écouter ou veiller

- **Écouter** : vous entendez la chambre en permanence, même écran éteint.
- **Alertes seules** : le son n'arrive pas en continu ; vous êtes prévenu dès que bébé pleure, avec un bouton **Écouter** dans la notification. Beaucoup plus économe en batterie et en données mobiles.

Les alertes sonnent sur le **volume alarme** : elles réveillent même téléphone en silencieux ou en vibreur. Faites un essai avant la nuit avec **Tester l'alerte** (**Réglages** → *Alertes*). Si Android le demande, autorisez l'**affichage plein écran** (l'écran d'alerte s'allume, même téléphone verrouillé) et, si vous utilisez le mode **Ne pas déranger** sans autoriser les alarmes, donnez l'accès à Babyphone.

Téléphone verrouillé, l'**écran d'alerte** montre l'état de la chambre en direct et la jauge de bruit, sans déverrouiller :

- pleurs : **Écouter la chambre**, **Reporter 10 min** ou **Couper l'alarme** (elle sonnera de nouveau si bébé pleure encore) ;
- téléphone bébé injoignable ou micro coupé : **J'ai vu**. L'alarme sonne toutes les 30 secondes pendant 5 minutes, puis toutes les 2 minutes, tant que personne ne répond. Après « J'ai vu », un rappel sonne toutes les 10 minutes tant que la panne dure. Le même bouton existe sur la notification et dans l'application.

### Reporter une alerte de 10 minutes

Vous êtes déjà levé, ou bébé râle avant de se rendormir : touchez **Reporter 10 min** sur la notification ou l'écran d'alerte, ou **Reporter les alertes 10 min** dans l'application. Ce téléphone ne sonne plus pour les pleurs, les bruits et les mouvements pendant 10 minutes ; le halo et le journal continuent de les montrer. Si bébé pleure encore après, l'alarme sonne de nouveau dans les 30 secondes environ.

- Un bandeau et la notification permanente disent jusqu'à quand, avec **Réactiver** pour y mettre fin.
- Seul ce téléphone se tait : l'autre parent reste prévenu.
- Une panne (téléphone bébé injoignable, micro coupé, écoute arrêtée) sonne quand même.

Sur l'écran d'écoute :

- **Me prévenir pour** : *Bruit ou mouvement* (par défaut), *Pleurs* seulement, ou *Rien*.
- **Calme depuis…** : le temps écoulé depuis la dernière alerte, ou depuis que la surveillance tourne sans trou (une coupure remet le compteur à zéro). « Calme » ne s'affiche que si le téléphone bébé répond vraiment et que sa détection est active. En dessous : la luminosité de la chambre (et sa température si le téléphone bébé a ce capteur, ce qui est rare).
- **En pause** : aucune alerte de pleurs ne peut arriver, parce qu'un parent parle ou qu'une berceuse trop forte couvre les pleurs. Dans ce second cas, baissez son volume, directement depuis votre téléphone.
- **Micro coupé** : le téléphone bébé est joignable, mais un appel ou une autre application lui a pris le micro. Une notification prioritaire vous prévient au bout de 20 secondes environ ; la surveillance reprend seule dès que le micro est libre.
- **Mode nuit** : écran noir à luminosité minimale, avec l'essentiel (calme ou alerte, niveau sonore). Touchez l'écran pour en sortir.
- **Bruit dans la chambre** : une jauge en direct, avec un trait qui marque le seuil d'alerte, et l'historique de la dernière minute. Elle fonctionne aussi en mode alertes seules, sans écouter le son.
- Si la liaison est coupée et ne revient pas, une notification prioritaire vous prévient : 30 à 40 secondes après le dernier signe de vie du téléphone bébé à la maison, jusqu'à une minute environ par le NAS.
- Si Android empêche l'écoute de démarrer ou de reprendre, la notification **Écoute arrêtée** vous réveille : touchez **Relancer l'écoute**.
- Les alertes passent par les notifications : si elles sont coupées pour Babyphone, un bandeau rouge l'indique, avec un bouton **Autoriser**, et **Alertes seules** ne démarre pas.

Pendant l'écoute :

- **Vidéo** : allume la caméra du téléphone bébé, le temps que vous regardez. **Photo** enregistre l'image affichée dans votre galerie (*Images › Babyphone*). En quittant l'application, la vidéo continue dans une petite fenêtre (image dans l'image).
- **Maintenir pour parler** : votre voix sort sur le téléphone bébé tant que vous appuyez ; le pouce peut glisser, seul le fait de le lever coupe le micro. Le reste du temps, le téléphone bébé ne joue aucun son reçu.
- **Veilleuse** : allume une lumière douce sur l'écran du téléphone bébé (l'application doit y être ouverte).
- **Berceuse** : un appui lance la dernière choisie (Brahms la première fois). Pendant qu'elle joue, le même bouton devient **Arrêter la berceuse** ; la notification permanente permet aussi de l'arrêter sans ouvrir l'application. Le son s'éteint en 3 secondes, pour ne pas réveiller bébé.
- **Berceuses** (plus bas) : six mélodies à la harpe, au piano et au vibraphone, et cinq bruits apaisants, avec arrêt automatique (15 minutes pour une mélodie, 30 pour un bruit).
- **Volume du téléphone bébé** : se règle depuis votre téléphone, avant ou pendant la berceuse. C'est le même que celui des touches du téléphone bébé, et il vaut aussi pour votre voix quand vous parlez.
- Pendant une berceuse, les pleurs restent surveillés : le téléphone bébé reconnaît le son qu'il joue et l'ignore. Plus la berceuse est forte, moins les pleurs ressortent : préférez un volume modéré, et des pleurs faibles peuvent passer inaperçus.
- **Détection de mouvement** (dans sa carte, plus bas) : la caméra du téléphone bébé reste allumée et prévient quand bébé bouge (3 sensibilités). L'image est analysée sur le téléphone bébé, rien n'est enregistré ni envoyé. Plus fiable avec la veilleuse ou une lumière tamisée ; le téléphone bébé chauffe un peu plus, gardez-le branché.

Réglages du téléphone parent : **Volume d'écoute** *Renforcé ×2* ou *×4* pour entendre les sons faibles (le bruit de fond est amplifié aussi).

## Journal de la nuit

Le téléphone parent note chaque alerte (pleurs, bruit, mouvement), les coupures, la batterie faible du téléphone bébé, le début et la fin de la surveillance. Pour chaque nuit (de midi à midi) :

- **Réveils avec pleurs** et **épisodes d'activité** (alertes à moins de 10 minutes d'écart), avec leur durée totale ;
- **plus long calme** et **durée de surveillance** ;
- la chronologie, à **partager** en texte (avec un pédiatre, par exemple).

Le journal reste 14 jours sur le téléphone parent seulement, sans aucun son ni image ; *Effacer le journal* le supprime.

## Sensibilité

Le seuil d'alerte suit le bruit de fond de la chambre (ventilateur, bruit blanc, rue) : il se cale pendant la première minute, puis s'ajuste en continu. Sur le téléphone bébé, *Réglages → Sensibilité de la détection* règle l'écart avec ce bruit de fond :

- **Faible** : 18 dB au-dessus, seulement les pleurs francs ;
- **Moyenne** : 12 dB, réglage conseillé ;
- **Élevée** : 7 dB, pleurs faibles ou lointains, au prix de quelques fausses alertes.

## Écran du téléphone bébé

Tant que la surveillance tourne et que l'application est affichée, l'écran reste allumé, puis passe au noir, luminosité minimale, au bout de 30 secondes. Un appui réaffiche les commandes. Au premier démarrage, l'application demande l'autorisation de **fonctionner en arrière-plan** : acceptez-la, sur le téléphone bébé comme sur les téléphones parents, sinon certains téléphones (Samsung, Xiaomi, Huawei…) coupent la surveillance quand l'écran s'éteint.

## Écouter hors de la maison

Il faut le NAS configuré ([deploy/README.md](../deploy/README.md)), puis :

1. Téléphone bébé : *Réglages → Accès à distance* → **Scanner le QR code du NAS** (affiché dans l'administration du NAS), ou saisir l'adresse (par exemple `monbebe.duckdns.org`) et le code d'enrôlement, puis **Enregistrer**. Attendre « Connecté au NAS ».
2. Ré-appairer votre téléphone (à la maison) pour qu'il apprenne l'adresse du NAS.
3. Hors du Wi-Fi, **Écouter** ou **Alertes seules** passent automatiquement par le NAS. De retour à la maison, l'écoute repasse d'elle-même par le Wi-Fi, en quelques secondes si le téléphone bébé y répond.

## Vie privée

- Rien n'est enregistré : ni le son, ni l'image. La détection de mouvement analyse l'image sur le téléphone bébé sans la garder ; seules les photos que vous prenez vous-même sont enregistrées, dans votre galerie.
- Le son, l'image, les alertes et les commandes sont chiffrés de bout en bout entre vos téléphones ; le NAS ne peut pas les lire.
- Aucun compte, aucune publicité, aucun service Google requis.

## En cas de problème

| Symptôme | Que faire |
| --- | --- |
| Le QR code n'est pas reconnu | Rapprocher le téléphone, éviter les reflets ; vérifier que les deux applications ont la même version |
| « Téléphone bébé injoignable » | Vérifier que le téléphone bébé est allumé, branché, sur le Wi-Fi, et que la notification « Babyphone actif » est présente |
| Pas d'alerte de pleurs | Regarder la jauge *Bruit dans la chambre* : si les pleurs ne dépassent pas le trait, augmenter la sensibilité ou rapprocher le téléphone du lit. Vérifier *Me prévenir pour* et les notifications du téléphone parent |
| « Micro coupé » | Un appel ou une autre application utilise le micro du téléphone bébé : raccrocher ou fermer l'application. Si rien ne l'utilise, arrêter puis relancer la surveillance |
| Pas de réglage du volume sur le téléphone parent | Mettre à jour l'application du téléphone bébé |
| « En pause · berceuse trop forte » | Baisser le **volume du téléphone bébé** depuis le téléphone parent. Si le message reste avec un son faible, mettre à jour l'application du téléphone bébé |
| « Aucune alerte ne peut sonner » | Les notifications de Babyphone sont coupées sur ce téléphone : toucher **Autoriser** |
| « Les deux téléphones ne sont pas à la même heure » | À distance, les messages datés de plus de 2 minutes d'écart sont refusés, par sécurité. Activer la date et l'heure automatiques dans les réglages des deux téléphones |
| Écho ou sifflement pendant un essai | Les deux téléphones sont trop proches : chacun capte le son de l'autre. Faire l'essai dans deux pièces différentes |
| Le téléphone bébé s'arrête écran éteint | Accepter l'autorisation d'activité en arrière-plan (carte rouge sur l'écran) ; sur Samsung, retirer aussi l'application des *Applications en veille* |
| « Refusé par le NAS » | Vérifier l'adresse et le code d'enrôlement ; après un changement de NAS, ressaisir le code |
| La veilleuse ne s'allume pas | Ouvrir l'application sur le téléphone bébé et laisser l'écran allumé |

Un babyphone ne remplace pas la surveillance d'un adulte et n'est pas un dispositif médical.
