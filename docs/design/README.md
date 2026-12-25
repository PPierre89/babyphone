# Charte graphique Babyphone

Babyphone transforme deux téléphones Android en babyphone audio et vidéo, chiffré de bout en bout, sans compte ni cloud : la maison suffit, le NAS de la famille sert de relais pour écouter à distance. Il sert à des parents fatigués, souvent dans le noir, souvent à moitié endormis. Son travail : **laisser dormir les parents, et les réveiller seulement quand il le faut.**

La charte s'appuie sur une image : **la lune-berceau**. Un croissant qui porte une petite lumière chaude, comme une veilleuse posée dans la chambre. Tout en découle : un fond de nuit violette plutôt qu'un noir neutre, l'ambre de la veilleuse comme couleur de marque, des formes rondes, une seule lueur à l'écran.

## Principes

1. **La nuit d'abord.** Le thème « Nuit » est le thème par défaut. Le téléphone bébé ne doit presque pas éclairer la chambre : en veille il passe au noir pur (`noir-veille`), luminosité minimale, avec un seul point ambre. Pas de blanc pur, pas de bleu vif, pas d'ombres.
2. **Un coup d'œil suffit.** À 3 h du matin, le parent doit savoir en une seconde si tout va bien. L'écran d'écoute s'ouvre sur le **halo** : un mot, une couleur, une durée. Le reste attend en dessous.
3. **Chaque couleur a un sens, et un seul.** Voir le tableau ci-dessous. Une couleur d'état n'est jamais décorative, et jamais seule : le mot et la forme changent avec elle.
4. **Rassurer sans jargon.** La sécurité est réelle (chiffrement de bout en bout, clés dans le téléphone, NAS qui ne lit rien) ; on la dit en mots de parent, avec le **sceau** sauge, là où la question se pose.
5. **Calme, pas mignon.** Pas d'oursons, de nuages ni de pastel sucré. Une typographie chaleureuse et douce fait le travail de tendresse ; le reste est sobre et précis.

### Ce que veut dire chaque couleur

| Couleur | Sens | Où |
| --- | --- | --- |
| `sauge` | tout va bien : calme, liaison établie, chiffré | halo « Calme », sceau, appairage réussi |
| `ambre` | la marque, l'action, la veilleuse ; « bruit » dans le halo | bouton principal, sélection, halo « Bruit », barres au-dessus du seuil |
| `corail` | il faut se lever : pleurs, injoignable, destruction | halo « Pleurs » et « Injoignable », bandeaux d'alerte, « Oublier » |
| `lavande` | la voix du parent | bouton « Maintenir pour parler », « Un parent vous parle » |
| `encre-douce` | en attente, secondaire | halo « Connexion… » et « En pause » (détection suspendue : jamais `sauge`, personne n'écoute), aides, unités |

Les couleurs qu'il faut distinguer diffèrent aussi en clarté, pas seulement en teinte, et chaque état a son mot : un parent daltonien lit « Pleurs », pas « rouge ».

## Voix et ton

Babyphone parle comme un proche qui veille : phrases courtes, verbes simples, vouvoiement, majuscule seulement en début de phrase. Il nomme les choses comme le parent les voit (la chambre, le téléphone bébé, le Wi-Fi de la maison), jamais comme le système les construit (pair, signalisation, TURN).

| Écrire | Plutôt que |
| --- | --- |
| Calme depuis 2 h 14 | Aucun événement détecté (02:14:00) |
| Téléphone bébé injoignable depuis 42 s | Erreur de connexion WebRTC |
| À distance via votre NAS, chiffré de bout en bout | Relais TURN, DTLS-SRTP |
| Autorisez l'activité en arrière-plan pour ne manquer aucune alerte. | Optimisation de batterie détectée. |
| Il reste dans la chambre | Mode émetteur |

- Un bouton dit ce qu'il fait, et le même mot suit toute l'action : « Ajouter un parent » → « Appairage en cours… » → « Léa est appairée ».
- Une erreur dit ce qui se passe et comment le régler, sans s'excuser.
- Un écran vide invite à agir : « Aucun parent pour l'instant : touchez Ajouter un parent. »
- Heures au format 24 h (`03:47`), durées en clair (`2 h 14`, `42 s`), espace insécable avant `%` et les unités.

## Fondations visuelles

### Couleurs

Deux thèmes, mêmes noms de jetons :

- **Nuit** (par défaut) : `fond` #120F1C, une encre violette, plus douce qu'un noir neutre ; `surface` #1C1829 pour les cartes ; texte `encre` #F2EADC, une crème lunaire.
- **Jour** (téléphone parent en journée) : `fond` #F2EFF6, une brume lavande ; cartes blanches ; texte #1D1830.

Sur le téléphone parent, le thème passe en Nuit de 20 h à 7 h, et à toute heure si le téléphone est en mode sombre ; un réglage permet de rester en Nuit ou de suivre le téléphone. Le mode nuit (écran noir) emploie toujours les couleurs du thème Nuit. Le téléphone bébé reste en Nuit quoi qu'il arrive : il vit dans la chambre. Tous les textes atteignent 4,5:1 sur leur fond dans les deux thèmes ; l'encre-douce reste au-dessus de 5,5:1.

### Typographie

- **Fraunces Soft** (`affichage`) : un serif aux terminaisons arrondies (axe SOFT au maximum). Il porte la chaleur de l'histoire du soir sans tomber dans l'enfantin. Le mot du halo tient sur une seule ligne, jamais coupé : sa taille s'ajuste au disque. Réservé au mot d'état du halo, aux titres d'écran et de carte, aux grands chiffres du journal.
- **Atkinson Hyperlegible Next** (`texte`) : dessiné pour les lecteurs malvoyants, chaque lettre est impossible à confondre (zéro pointé, I et l distincts). C'est exactement ce qu'il faut à quelqu'un qui lit sans lunettes, les yeux à demi fermés, luminosité au minimum. Tout le reste de l'interface.
- Texte courant à 16 px minimum, aides à 13 px. Chiffres tabulaires pour les heures, durées et pourcentages : ils ne doivent pas danser quand ils changent.
- Les deux polices sont sous licence OFL et embarquées dans l'APK (aucun téléchargement Google), en sous-ensembles latins.

### Espace et formes

- Écran : marges latérales `espace-5` (20), groupes séparés de `espace-6` (32), le halo entouré d'`espace-7` (48).
- **Tout ce qui se touche est rond** (`rayon-rond`) : boutons, puces, interrupteurs, actions, halo. Les conteneurs sont des rectangles très adoucis : cartes `rayon-m` (24), feuilles et choix du rôle `rayon-l` (32), champs et vidéo `rayon-s` (12).
- Cibles tactiles de 48 au moins, boutons de 56, bouton parler de 96 : tout se trouve à tâtons.

### Lumière plutôt qu'ombre

Pas d'ombres portées. L'élévation se dit par la teinte (`fond` → `surface` → `surface-haute`) et, une seule fois par écran, par une **lueur** : celle du halo, ou `lueur-ambre` sous le bouton principal quand il est seul.

### Mouvement

Un seul mouvement permanent : la **respiration du halo**. Lente (5 s) quand c'est calme, rapide (1,4 s) pendant les pleurs. Le reste ne bouge qu'en réponse à un geste (interrupteur, bouton parler qui rayonne pendant l'appui). Tout s'arrête si le système demande de réduire les animations. « Maintenir pour parler » suit le doigt : il peut glisser hors du bouton sans couper la parole.

### Iconographie

Un jeu d'icônes maison : grille de 24, trait de 1,8, extrémités et angles arrondis, aucun remplissage. Il reprend la douceur de Fraunces Soft. Icônes : micro, caméra, veilleuse (croissant), berceuse, cadenas, réglages, journal, appairer (QR), Wi-Fi, NAS, batterie, mouvement, température, photo, arrêt, écoute (casque), volume, cloche, report (réveil), plus, retour, alerte, échanger, téléphone, lumière, yeux clos (mode nuit). Les tracés sont dans l'app (`android/core/ui/.../BabyphoneIcons.kt`). Pas d'emoji dans l'interface.

## Logo

**La lune-berceau** : un croissant couché qui porte un point de lumière ambre. On y lit une lune, un berceau, une veilleuse, et un bébé qui dort au creux.

- **Signe** : `logo/babyphone-mark.svg` (nuit : croissant `encre` nuit #F2EADC, point ambre #F5A65B), `babyphone-mark-ink.svg` (jour : #1D1830 et #974E0A), `babyphone-mark-mono.svg` (une seule encre : icône de notification, icône thématique Android 13+).
- **Logotype** : « babyphone » en Fraunces Soft 580, bas de casse, à droite du signe. `babyphone-lockup.svg` (fond clair) et `babyphone-lockup-nuit.svg`.
- **Icône d'application** : signe sur `#1C1830` avec une lueur ambre derrière le point (`babyphone-app-icon.svg`). C'est aussi l'icône adaptative Android.
- Zone de protection : la hauteur du point tout autour. Taille minimale du signe : 16 px.
- Ne pas : changer les couleurs du point et du croissant, ajouter un contour ou une ombre, poser le signe sur une photo, redessiner le logotype dans une autre police.

## Structure des écrans

L'ordre est toujours le même, du plus urgent au plus rare. L'état et les gestes de la nuit tiennent sans défiler sur un écran de 360 × 740 :

1. **État** : le halo (parent) ou l'écran de veille noir (bébé).
2. **Gestes de la nuit** : parler, veilleuse, berceuse, vidéo, mode nuit. Le bouton « Berceuse » devient « Arrêter la berceuse » pendant qu'elle joue : l'arrêt est toujours au même endroit, en un appui.
3. **Ce qui demande attention** : bandeaux.
4. **Réglages et journal**, plus bas, dans des cartes.

Le **mode nuit** du parent et la **veille** du téléphone bébé sont des écrans noirs purs : seuls restent le nom de la chambre, l'état et une jauge, en encre à 40 %. « Pleurs » et « Injoignable » gardent leur pleine intensité : il faut les voir de loin. Un appui rend l'écran normal.

L'**écran d'alerte** s'affiche par-dessus le verrouillage : fond noir, thème Nuit à toute heure, le halo en direct et trois grands boutons au plus (écouter, reporter 10 min, couper l'alarme). Il se lit à demi réveillé : pas de réglage, pas de détail. En paysage, les boutons passent à droite du halo.

## Dans l'app Android

Le thème vit dans le module `core:ui` (`fr.penpenic.babyphone.core.ui.theme`) : `BabyphoneTheme`, `BabyphoneColors` (mêmes noms que ces jetons, en camelCase : `ambreVoile`, `encreDouce`…), `BabyphoneType`, `BabyphoneShapes`, et les composants `Halo`, `Horizon`, `ParlerButton`, `ActionRonde`, `Puces`, `Reglage`, `Carte`, `Bandeau`, `VolumeReglage`, `Sceau`. Les écrans des modules `feature:*` n'emploient aucune couleur en dur : ils passent par ces jetons.

## Fichiers

- `logo/` : signe, logotype et icône d'application en SVG.
- `OFL-Fraunces.txt`, `OFL-AtkinsonHyperlegibleNext.txt` : licences des polices embarquées dans `android/core/ui/src/main/res/font/` (instances statiques, sous-ensembles latins).
