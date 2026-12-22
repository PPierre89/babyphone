# ADR 0014 — Seuil adaptatif, indicateur de bruit, anti-écho et écran du téléphone bébé

- Statut : accepté
- Date : 2026-12-11, complété le 2026-12-22 (gel du bruit de fond pendant les pleurs)
- Complète : [ADR 0010](0010-detection-pleurs.md)

## Contexte

Premier essai réel, Wi-Fi des deux côtés :

1. aucune alerte, ni de pleurs ni de bruit ;
2. aucun moyen de voir ce que le téléphone bébé capte ;
3. de l'écho : le son de la chambre revenait par le téléphone bébé ;
4. le téléphone bébé se mettait en veille.

Causes :

1. Le seuil était fixe (-36 dBFS en sensibilité moyenne). Le gain du micro en mode `VOICE_RECOGNITION` varie beaucoup d'un téléphone à l'autre : sur certains, des pleurs à deux mètres n'atteignent jamais ce niveau. En plus, le téléphone parent ne prévenait par défaut que pour des pleurs reconnus, donc tout bruit sous la barre de la reconnaissance de hauteur passait sous silence.
2. Le niveau n'était affiché que sur le téléphone bébé.
3. Le téléphone bébé jouait tout son reçu, sans annulation d'écho (le son de la chambre est envoyé brut, pour la détection). Deux téléphones proches forment en plus une boucle acoustique, que rien dans le logiciel ne peut supprimer.
4. L'écran ne restait allumé qu'avec la veilleuse, et certains fabricants coupent les services en arrière-plan malgré le service de premier plan.

## Décision

1. **Seuil relatif au bruit de fond** : 20e centile des niveaux de la dernière minute (histogramme à 1 dB, fenêtres de 40 ms), plus un écart réglé par la sensibilité (faible 18 dB, moyenne 12 dB, élevée 7 dB), borné entre -62 et -18 dBFS. Reconnaissance des pleurs un peu élargie : fondamentale de 250 à 900 Hz, clarté 0,5, 30 % de fenêtres voisées. Le téléphone parent prévient désormais pour **tout bruit** par défaut (migration des réglages existants, `configVersion` 2).
   **Gel pendant les pleurs** (2026-12-22) : le bruit de fond ne peut que baisser tant que des pleurs ont été reconnus depuis moins de 60 s. Des pleurs presque ininterrompus deviennent sinon leur propre bruit de fond : sur des pleurs simulés de 4 minutes, les alertes s'arrêtaient après 31 s. Le gel dure au plus 30 minutes d'affilée, pour qu'un son aigu permanent (alarme, jouet) finisse par être appris.
2. **Indicateur de bruit** : message `level` (niveau et seuil, toutes les 400 ms), envoyé seulement aux parents dont l'écran d'écoute est affiché (commande `levels`), pour ne pas réveiller la radio toute la nuit. Jauge avec le repère du seuil et historique d'une minute, sur les deux téléphones.
3. **Haut-parleur du téléphone bébé coupé par défaut**, ouvert uniquement entre les commandes `talk` *on* et *off* du parent (filet de sécurité : 5 minutes, fin de session, perte de liaison). Pendant ce temps, le micro du bébé envoie du silence et la détection est suspendue. Côté parent, le micro est coupé au niveau du module audio hors appui. L'écran rappelle de faire les essais dans deux pièces différentes.
4. **Écran du téléphone bébé** allumé tant que la surveillance tourne et que l'application est affichée, assombri (noir, luminosité minimale) après 30 s sans contact. Demande d'exemption d'optimisation de batterie au démarrage, et carte de rappel tant qu'elle n'est pas accordée, sur les deux téléphones.

## Conséquences

- Les alertes ne dépendent plus du micro du téléphone, mais une chambre très bruyante relève le seuil : la jauge permet de le constater.
- Un son aigu et permanent pris pour des pleurs alerte jusqu'à 30 minutes avant d'être appris. C'est voulu : mieux vaut une alerte de trop que des pleurs passés sous silence.
- Le téléphone bébé ne peut plus jouer de son sans action explicite d'un parent : un défaut côté parent ne peut pas transformer le téléphone bébé en haut-parleur.
- Les deux téléphones doivent être mis à jour ensemble : un téléphone bébé à jour avec un téléphone parent ancien n'ouvre jamais son haut-parleur (« Parler » muet).
- Un écran allumé consomme un peu plus ; le téléphone bébé doit rester branché, ce que l'application conseillait déjà.
- Le serveur relaie un type de message de plus (`level`), toujours scellé de bout en bout.
