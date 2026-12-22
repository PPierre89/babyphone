# ADR 0010 — Détection des pleurs par analyse de hauteur, sans modèle téléchargé

- Statut : accepté, à réévaluer après la bêta
- Date : 2026-12-08
- Complété par : [ADR 0014](0014-detection-adaptative-echo-veille.md) (seuils devenus relatifs au bruit de fond : les valeurs ci-dessous sont celles du départ), [ADR 0018](0018-detection-pendant-berceuse.md) (la détection continue pendant une berceuse)

## Contexte

Les parents veulent être prévenus des pleurs, pas de chaque bruit de la rue. Le plan initial prévoyait un second étage de classification par YAMNet (TensorFlow Lite) après le seuil sonore. Contraintes : tout doit tourner sur un vieux téléphone branché toute la nuit, sans envoyer le son nulle part, et l'APK ne doit dépendre d'aucun service Google.

## Options étudiées

| Option | Pour | Contre |
| --- | --- | --- |
| Seuil sonore seul | Très économe | Alerte pour tout bruit |
| **Seuil + analyse de hauteur (autocorrélation)** | Aucune dépendance, quelques dizaines de lignes testées, calcul seulement sur les fenêtres bruyantes | Heuristique : moins précise qu'un modèle entraîné |
| YAMNet (TFLite) | Classes « Baby cry » entraînées | +4 Mo de modèle et ~1 Mo de runtime, modèle à récupérer hors des dépôts Maven, calcul plus lourd |

## Décision

Deux étages dans `SoundDetector` :

1. Fenêtres de 40 ms ; on continue seulement si au moins la moitié des fenêtres des 3 dernières secondes dépassent le seuil (réglable : faible −28, moyen −36, élevé −44 dBFS). Les inspirations entre deux cris ne remettent pas le compteur à zéro.
2. Sur les fenêtres bruyantes, fréquence fondamentale par autocorrélation normalisée. Pleurs si au moins 40 % d'entre elles sont nettement voisées entre 250 et 750 Hz (la voix d'un adulte est plutôt entre 85 et 255 Hz, un choc n'a pas de hauteur nette).

L'alerte porte le type (`cry` ou `noise`) ; chaque parent choisit d'être prévenu pour les pleurs, pour tout bruit, ou jamais. Délai de garde de 30 s entre deux alertes. Détection en pause pendant une berceuse (sinon elle se déclencherait sur la musique).

## Conséquences

- Fausses alertes possibles sur un chant aigu ou certains jouets ; pleurs faibles ou gémissements parfois classés « bruit » : le réglage « tout bruit » reste disponible.
- Interface `SoundDetector` stable : un classifieur YAMNet pourra remplacer l'étage 2 si la bêta montre un besoin.
