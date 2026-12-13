# 0017 — Charte graphique « lune-berceau »

## Contexte

L'interface reprenait les composants Material 3 par défaut (cartes grises, puces, interrupteurs), avec un thème sombre ambre. Elle fonctionnait, mais ne donnait pas l'état de la chambre d'un coup d'œil, n'avait pas d'identité, et laissait les couleurs varier d'un écran à l'autre. Un babyphone se lit la nuit, à moitié endormi, souvent dans le noir.

## Décision

Une charte propre, décrite dans [docs/design/](../design/), appliquée par le module `core:ui` :

- **Thème Nuit par défaut**, toujours actif sur le téléphone bébé ; thème Jour pour le parent si le système est clair. Pas de couleurs dynamiques (Material You) : un état garde la même couleur sur tous les téléphones.
- **Un sens par couleur** : sauge = tout va bien, ambre = la marque et le bruit, corail = pleurs et injoignable, lavande = la voix du parent.
- **Le halo** : l'état de la chambre en un mot, une couleur et une durée, en tête de l'écran d'écoute.
- **Typographies embarquées** (aucun téléchargement Google) : Fraunces Soft pour l'affichage, Atkinson Hyperlegible Next pour le texte. Instances statiques en sous-ensembles latins, environ 165 Ko au total, sous licence OFL.
- **Icônes maison** (trait 1,8, angles arrondis) en tracés vectoriels, sans dépendance à `material-icons-extended`.
- **Composants partagés** (`Halo`, `Carte`, `Bandeau`, `Sceau`, `Puces`, `Reglage`, `ActionRonde`, `ParlerRond`, boutons) : les écrans des modules `feature:*` n'emploient plus de couleur en dur.

## Conséquences

- La logique (services, état, réseau) ne change pas : seuls les écrans et les ressources changent.
- Les textes d'interface évoluent (choix du rôle, chemins chiffrés, états du halo) ; les notifications gardent leurs textes.
- Toute nouvelle couleur passe par `BabyphoneColors` et la charte, pas par un `Color(0x…)` dans un écran.
