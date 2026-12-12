# ADR 0016 — Fonctions alignées sur la concurrence

- Statut : accepté
- Date : 2026-12-12

## Contexte

Comparaison avec les applications de babyphone les plus utilisées (BabyRadar, Bibino, Cloud Baby Monitor, Annie, Dormi, Hushlet) : elles proposent presque toutes un **journal d'activité** et un résumé de sommeil, la **détection de mouvement**, un **mode nuit** à l'écran atténué, une **écoute renforcée**, des photos, l'image dans l'image, et parfois la luminosité ou la température de la chambre. Elles reposent sur un nuage : leur « administration » est celle du fournisseur. La nôtre est le NAS de la famille ; il lui manquait de quoi dépanner seul (diagnostic), suivre l'activité et savoir quelle version tourne où.

## Décision

Application :

1. **Journal de la nuit** sur le téléphone parent (fichier local, 14 jours, hors sauvegarde cloud) : alertes, coupures, batterie, début et fin ; nuit de midi à midi ; épisodes = alertes à moins de 10 minutes d'écart ; résumé (réveils avec pleurs, activité, plus long calme, durée), partage en texte, effacement.
2. **Détection de mouvement** sur le téléphone bébé, désactivée par défaut : image réduite à une grille 32×24, décalage global retiré (exposition, lumière qu'on allume), bruit de capteur appris sur les images calmes, 3 images sur 6 au-dessus du seuil, répit de 30 s, 3 sensibilités. Aucune image conservée ni envoyée : seule l'alerte `motion` part.
3. **Capteurs** : luminosité (lux) et température ambiante si le téléphone en a un vrai capteur, dans le statut.
4. Côté parent : **écoute renforcée** (gain ×2 ou ×4 sur la piste reçue), **mode nuit** (fenêtre noire, luminosité minimale, écran allumé), **photo** de la vidéo dans la galerie sur action explicite, **image dans l'image** pendant la vidéo, « **calme depuis** ».

Administration du NAS :

5. **Diagnostic** : version et mise à jour disponible, domaine, adresse publique, DNS, certificat, accès des téléphones (appel de `/healthz` par le domaine), relais 4G (date de la dernière session, preuve que les ports UDP sont redirigés), enrôlement, mot de passe ; chaque anomalie avec sa marche à suivre.
6. **Journal persistant** (`events.jsonl`, 1 000 derniers événements), filtre par type, export CSV (formules neutralisées).
7. **Statistiques** par jour (`stats.json`, 60 jours) : connexions, alertes relayées (compteur seulement), sessions relais, refus.
8. **Appareils** : version de l'application (champ `app` facultatif de `auth`) et dernière connexion, écrites au plus une fois par minute.
9. **Mises à jour** : lecture quotidienne de la dernière version publiée sur GitHub (`UPDATE_CHECK=false` pour couper) ; thème clair si le navigateur l'est.

## Écarté

- Enregistrement de sons ou de vidéos (Bibino, Annie) : contraire au principe « rien n'est enregistré ».
- Suivi simultané de plusieurs bébés sur un même écran : un service d'écoute par bébé, à revoir si le besoin se présente.
- Sauvegarde et restauration depuis l'administration : les données du NAS sont reconstructibles (réenrôlement).

## Conséquences

- Avec la détection de mouvement, la caméra du téléphone bébé reste allumée : plus de consommation, téléphone à garder branché. Elle est moins fiable dans le noir complet.
- Le NAS connaît en plus la version de l'application de chaque téléphone et le nombre d'alertes relayées par jour (métadonnées, voir securite.md).
- Le NAS contacte `api.github.com` une fois par jour, sans envoyer d'autre information que sa version dans l'en-tête User-Agent.
