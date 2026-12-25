# ADR 0018 — Détecter les pleurs pendant une berceuse

- Statut : accepté, à confirmer sur de vrais téléphones
- Date : 2026-12-22
- Complété par : [ADR 0020](0020-berceuses-volume-report.md) (filtre adapté à de vrais instruments, nouvelles mesures)
- Complète : [ADR 0010](0010-detection-pleurs.md), [ADR 0014](0014-detection-adaptative-echo-veille.md)

## Contexte

La détection était coupée pendant toute la berceuse (jusqu'à 2 h), au moment où l'on veut justement savoir si l'enfant se calme. Le haut-parleur est à quelques centimètres du micro, et les mélodies sont jouées entre 196 et 523 Hz, dans la bande où l'on cherche les pleurs : laisser le détecteur tourner tel quel donne une fausse alerte « Pleurs » toutes les 30 s.

## Options étudiées

| Option | Pour | Contre |
| --- | --- | --- |
| Relever le seuil | Une ligne | Les mélodies restent prises pour des pleurs ; les vrais pleurs passent sous le seuil |
| Annulation d'écho d'Android | Déjà dans le téléphone | Qualité très variable, atténue aussi les pleurs, indisponible sur certains modèles |
| Couper la berceuse quelques secondes pour écouter | Fiable | Un bruit blanc qui s'interrompt réveille |
| **Retirer du micro ce que le téléphone joue, en puissance et par bande** | Aucune dépendance, indifférent aux phases et au modèle de téléphone, testable sur la JVM | Moins sensible que dans le silence |

## Décision

`LullabyPlayer` donne au détecteur chaque trame qu'il envoie au haut-parleur. `PlaybackFilter` en déduit ce que le micro devrait entendre, par fenêtre de 40 ms et par bande de 62,5 Hz (187 à 4 000 Hz) :

1. **Retard** entre le son envoyé et le son capté, cherché entre 0 et 2,5 s par ressemblance des variations.
2. **Gain** de chaque bande : 30e centile de l'écart entre le micro et la référence, appris en continu, presque figé pendant des pleurs.
3. **Reste** : ce qui dépasse la berceuse de 9 dB (15 en sensibilité faible) dans au moins 4 bandes à la fois passe dans les deux étages habituels (niveau, puis hauteur).
4. **Contrôle** avant la première alerte d'un épisode : si ce qui dépasse suit encore la berceuse (volume changé, son coupé un instant), le filtre se règle à nouveau, 5 s environ, au lieu d'alerter.

La détection se dit **aveugle** (`detectionPaused`, halo « En pause ») si la berceuse est si forte que des pleurs francs n'en ressortiraient pas, ou si elle fait saturer le micro. Le réglage des premières secondes n'est annoncé qu'au-delà de 10 s.

## Mesures

Simulation : les vraies ambiances de `SoundSynth`, des téléphones et des chambres tirés au hasard (retard, réponse, distorsion, réverbération), et les 40 enregistrements de pleurs du jeu public ESC-50 (non inclus dans le dépôt : licence non commerciale).

| Mesure | Résultat |
| --- | --- |
| Berceuse seule, 27 h (9 ambiances, 30 téléphones) | aucune fausse alerte |
| Même chose sans le filtre, mélodies | une fausse alerte « Pleurs » toutes les 30 s |
| Pleurs 20 dB au-dessus de la berceuse | 320 alertes sur 320 |
| Pleurs 10 dB au-dessus | 319 sur 320, délai médian 1,9 s, 11 s au plus dans 90 % des cas |
| Pleurs 5 dB au-dessus | 298 sur 320 |
| Pleurs au même niveau que la berceuse | 227 sur 320 |
| Calcul (ordinateur) | 2 ms par seconde de son, seulement pendant une berceuse |

## Conséquences

- La surveillance continue pendant la berceuse ; « Calme depuis » ne repart plus de zéro.
- Plus la berceuse est forte près du téléphone, moins les pleurs ressortent : le guide conseille un volume modéré.
- Une berceuse jouée par un autre appareil n'est pas connue du filtre : elle reste un bruit de la chambre.
- Un changement de volume, d'enceinte ou de source du micro demande quelques secondes de réglage.
- Les bruits blanc et rose très forts couvrent aussi les pleurs pour l'oreille : l'application le dit au lieu d'afficher « Calme ».
