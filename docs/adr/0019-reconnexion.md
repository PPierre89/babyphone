# ADR 0019 — Retrouver le téléphone bébé, et dire quand il se tait

- Statut : accepté
- Date : 2026-12-22
- Complète : [ADR 0007](0007-signalisation-locale.md) (délais de la liaison Wi-Fi), [ADR 0009](0009-acces-distant.md)

## Contexte

- Le serveur Wi-Fi du téléphone bébé changeait de port à chaque surveillance. Sur une box qui bloque la découverte automatique (mDNS), le parent ne le retrouvait plus : il fallait refaire l'appairage.
- Le NAS n'était essayé qu'après l'échec du Wi-Fi : plusieurs secondes perdues à chaque reconnexion en 4G. Et une fois passé par le NAS, le parent y restait, même revenu à la maison.
- « Injoignable » était compté à partir de la fermeture de la liaison, elle-même constatée 30 à 75 s après le dernier signe de vie : l'alerte arrivait bien plus tard que les 30 s annoncées.
- Un micro pris par un appel laissait « Calme » à l'écran, et un refus d'Android de relancer l'écoute l'arrêtait sans rien dire.

## Décision

1. **Même port** d'une surveillance à l'autre (retenu dans la configuration, un autre est pris s'il est occupé), et **adresse dans l'état** (`lan`), scellée de bout en bout : un parent passé par le NAS sait où trouver le téléphone bébé. Seule une adresse IPv4 privée est acceptée, et la clé épinglée reste vérifiée.
2. **Deux chemins à la fois** : le Wi-Fi part avec 3 s d'avance (aucune sans Wi-Fi), puis le NAS ; le premier qui aboutit l'emporte, l'autre est refermé.
3. **Retour au Wi-Fi** : passé par le NAS, le parent réessaie le Wi-Fi après 3 s, 30 s et 2 min, puis toutes les 5 min, et à chaque changement de Wi-Fi. Ce passage voulu ne compte pas comme une coupure, et « Calme depuis » continue.
4. **Silence compté depuis le dernier signe de vie** : liaison Wi-Fi fermée après 20 s sans `ping` (10 s entre deux) ; `status` redemandé après 35 s de silence, liaison fermée après 45 s. « Injoignable » : 30 s après le dernier signe de vie, et jamais avant un nouvel essai.
5. **Ce qui s'arrête le dit** : `micLost` quand le micro n'a rien donné pendant 20 s ou qu'Android le rend muet (halo rouge « Micro coupé », notification prioritaire), et notification « Écoute arrêtée » si Android refuse la relance du service.

## Écarté

- Garder les deux liaisons ouvertes en permanence : deux fois plus de réveils du téléphone, pour gagner une à deux secondes lors d'une coupure.
- Port fixe pour tous : il pourrait être pris par une autre application, et signalerait un babyphone à tout le Wi-Fi.
- Saisie manuelle de l'adresse : inutile avec un port stable et l'adresse reçue par le NAS.

## Conséquences

- Sans mDNS **et** sans NAS, un téléphone bébé dont la box change l'adresse IP reste introuvable : réserver son adresse dans la box, ou refaire l'appairage.
- Un essai Wi-Fi toutes les 5 min quand le parent est sur un autre Wi-Fi que celui de la maison : il vise l'adresse privée connue, et n'aboutit que si la clé est celle du téléphone bébé.
- Les versions mélangées restent compatibles : tous les nouveaux champs sont facultatifs.
- Délais à confirmer sur de vrais téléphones, écran éteint (voir [test-terrain.md](../test-terrain.md)).
