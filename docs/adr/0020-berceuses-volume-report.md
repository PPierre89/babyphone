# ADR 0020 — De vraies berceuses, un seul volume, et des alertes qu'on peut reporter

- Statut : accepté, à confirmer sur de vrais téléphones
- Date : 2026-12-25
- Complète : [ADR 0011](0011-fonctions-v1.md) (berceuses), [ADR 0018](0018-detection-pendant-berceuse.md) (détection pendant une berceuse)

## Contexte

Retours d'usage :

- les mélodies étaient désagréables : une note à la fois, un son de synthèse (une sinusoïde et deux harmoniques), une boucle de vingt à trente secondes, et des notes coupées net. Les battements de cœur (55 Hz) ne sortaient pas du haut-parleur d'un téléphone ;
- le parent ne pouvait pas régler le volume du téléphone bébé ;
- arrêter la berceuse demandait de faire défiler l'écran, puis de trouver la bonne puce parmi celles qui en lancent une ;
- une alerte ne pouvait être que coupée : elle sonnait de nouveau 30 s plus tard, même si le parent était déjà auprès de l'enfant.

## Décisions

### Berceuses

| Option | Pour | Contre |
| --- | --- | --- |
| Enregistrements complets (Ogg, Opus) | Qualité maximale | Décodage par Android, non testable sur la JVM ; droits à vérifier piste par piste ; 1 à 2 Mo chacune |
| Meilleure synthèse | Aucun fichier | Reste un son de synthèse |
| **Quelques vraies notes enregistrées, et des partitions dans le code** | Vrais instruments, 3,4 Mo pour toutes les berceuses, même code sur la JVM et le téléphone, arrangements modifiables | Arrangements à écrire |

- 36 notes de harpe, de piano et de vibraphone de la Versilian Community Sample Library, versée au domaine public (CC0), les autres obtenues par transposition de trois demi-tons au plus (`Instrument`). Ressources Java du module `core:media`.
- Six morceaux du domaine public (`Lullabies`) : les quatre d'avant, réarrangés, plus le premier prélude de Bach et le canon de Pachelbel. Une mélodie, un accompagnement en arpèges, un changement d'instrument en route, une à trois minutes avant de recommencer. `ScoreBuilder` refuse une mesure fausse ; il ajoute les nuances, les ralentis et l'écho d'une petite pièce.
- Vagues et battements de cœur refaits ; toutes les ambiances ont la même force à l'oreille.
- Le son monte en 3 s et s'éteint en 3 s à l'arrêt (10 s en fin de minuterie, comme avant).

### Volume

Un seul volume, celui du téléphone bébé (« multimédia »), réglé par ses touches, son écran ou un parent (commande `volume`). Il vaut aussi pour la voix des parents. `status.volume` porte le volume réellement appliqué ; son absence indique un téléphone bébé pas à jour : le parent le dit, garde le niveau modéré d'avant et ne propose pas les deux nouveaux morceaux, dont le nom inconnu serait pris pour un arrêt.

### Arrêt

« Berceuse » rejoint les gestes de la nuit, à la place de « Mouvement », qui est un réglage et passe dans sa carte. Pendant la lecture, ce bouton devient « Arrêter la berceuse ». Si le téléphone bébé ne confirme pas en 6 s, l'écran le dit. La notification permanente permet aussi l'arrêt.

### Report

« Reporter 10 min » fait taire ce téléphone pour les pleurs, bruits et mouvements. Le halo et le journal continuent.

- Une panne (injoignable, micro coupé, écoute arrêtée) sonne quand même : le parent croirait sinon la chambre surveillée.
- Le report n'est pas enregistré : si Android relance l'écoute, les alertes sonnent.
- Rien ne sonne à la fin du report si bébé s'est calmé ; s'il pleure encore, l'alerte suivante sonne.

## Conséquence sur la détection

Le filtre de l'ADR 0018 était réglé sur des sons à trois harmoniques. Avec de vrais instruments, il prenait la berceuse pour des pleurs. Trois changements :

1. une bande compte comme jouée jusqu'à 55 dB sous le total (35 avant) : les harmoniques faibles d'un instrument ressortent au micro d'un petit haut-parleur, qui éteint surtout les graves ;
2. la déformation du haut-parleur a son propre gain par bande, au lieu d'être mêlée au son joué ;
3. rien n'est appris pendant les silences de la musique : la reprise paraissait sinon 20 dB plus forte qu'elle n'est, et la détection se disait aveugle.

Simulation, sur des téléphones et des chambres tirés au hasard, avec les 11 ambiances et les 40 enregistrements de pleurs du jeu public ESC-50 (non inclus dans le dépôt : licence non commerciale) :

| Mesure | Filtre précédent, nouvelles berceuses | Nouveau filtre |
| --- | --- | --- |
| Berceuse seule | 46 fausses alertes en 3 h | aucune en 22 h |
| Pleurs 20 dB au-dessus de la berceuse | 419 sur 440 | 430 sur 440 |
| 10 dB au-dessus | 419 sur 440 | 430 sur 440, délai médian 1,6 s |
| 5 dB au-dessus | 401 sur 440 | 411 sur 440 |
| Même niveau | 340 sur 440 | 340 sur 440 |

Les anciennes berceuses ne donnent aucune fausse alerte non plus avec le nouveau filtre (11 h). `RandomPhonesTest` garde une version réduite de ce banc, avec des tirages qui trompaient l'ancien filtre.

## Conséquences

- L'APK grossit d'environ 3,5 Mo.
- Le volume du téléphone bébé reste où le parent l'a mis après la berceuse.
- Au volume maximal, posé tout près, le téléphone bébé peut encore se dire aveugle : l'écran du parent propose de baisser, et permet maintenant de le faire.
- Jamais essayé sur de vrais téléphones : la simulation ne remplace pas `docs/test-terrain.md`.
