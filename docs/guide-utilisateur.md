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

1. Téléphone bébé : **Appairer un parent**. Un QR code s'affiche pendant 2 minutes.
2. Téléphone parent : **Appairer un téléphone bébé**, puis viser le QR code.
3. « Appairé » s'affiche des deux côtés. Recommencer pour chaque parent (un QR code par téléphone).

Seuls les téléphones appairés peuvent écouter. Pour retirer un téléphone (perdu, vendu) : téléphone bébé → *Téléphones parents appairés* → **Retirer**. Il perd l'accès immédiatement.

## Écouter ou veiller

- **Écouter** : vous entendez la chambre en permanence, même écran éteint.
- **Veille** : le son n'arrive pas en continu ; vous êtes prévenu dès que bébé pleure, avec un bouton **Écouter** dans la notification. Beaucoup plus économe en batterie et en données mobiles.
- **Me prévenir pour** : *Pleurs* (par défaut), *Tout bruit*, ou *Rien*.
- Si le téléphone bébé ne répond plus pendant 30 secondes, une notification prioritaire vous prévient.

Pendant l'écoute :

- **Vidéo** : allume la caméra du téléphone bébé, le temps que vous regardez.
- **Maintenir pour parler** : votre voix sort sur le téléphone bébé tant que vous appuyez.
- **Veilleuse** : allume une lumière douce sur l'écran du téléphone bébé (l'application doit y être ouverte).
- **Berceuses** : bruit rose, vagues, battements de cœur ou mélodies, avec arrêt automatique. La détection des pleurs est en pause pendant le son.

## Sensibilité

Sur le téléphone bébé, *Réglages → Sensibilité de la détection* :

- **Faible** : seulement les pleurs francs (chambre bruyante, rue passante) ;
- **Moyenne** : réglage conseillé ;
- **Élevée** : pleurs faibles ou lointains, au prix de quelques fausses alertes.

## Écouter hors de la maison

Il faut le NAS configuré ([deploy/README.md](../deploy/README.md)), puis :

1. Téléphone bébé : *Réglages → Accès à distance* → **Scanner le QR code du NAS** (affiché dans l'administration du NAS), ou saisir l'adresse (par exemple `monbebe.duckdns.org`) et le code d'enrôlement, puis **Enregistrer**. Attendre « Connecté au NAS ».
2. Ré-appairer votre téléphone (à la maison) pour qu'il apprenne l'adresse du NAS.
3. Hors du Wi-Fi, **Écouter** ou **Veille** passent automatiquement par le NAS.

## Vie privée

- Rien n'est enregistré : ni le son, ni l'image.
- Le son, l'image, les alertes et les commandes sont chiffrés de bout en bout entre vos téléphones ; le NAS ne peut pas les lire.
- Aucun compte, aucune publicité, aucun service Google requis.

## En cas de problème

| Symptôme | Que faire |
| --- | --- |
| Le QR code n'est pas reconnu | Rapprocher le téléphone, éviter les reflets ; vérifier que les deux applications ont la même version |
| « Téléphone bébé injoignable » | Vérifier que le téléphone bébé est allumé, branché, sur le Wi-Fi, et que la notification « Babyphone actif » est présente |
| Pas d'alerte de pleurs | Augmenter la sensibilité, rapprocher le téléphone du lit, vérifier *Me prévenir pour* et les notifications du téléphone parent |
| « Refusé par le NAS » | Vérifier l'adresse et le code d'enrôlement ; après un changement de NAS, ressaisir le code |
| La veilleuse ne s'allume pas | Ouvrir l'application sur le téléphone bébé et laisser l'écran allumé |

Un babyphone ne remplace pas la surveillance d'un adulte et n'est pas un dispositif médical.
