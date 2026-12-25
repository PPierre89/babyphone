# ADR 0011 — Vidéo, talk-back, veilleuse et berceuses

- Statut : accepté
- Date : 2026-12-08
- Complété par : [ADR 0020](0020-berceuses-volume-report.md) (berceuses jouées par de vraies notes enregistrées, volume réglable à distance)

## Décisions

**Vidéo à la demande.** La caméra du téléphone bébé ne s'allume que si un parent la demande et s'éteint dès que plus personne ne regarde. Activer ou couper la vidéo ouvre une nouvelle session WebRTC plutôt qu'une renégociation : coupure du son d'environ une seconde, mais aucun cas de « glare » à gérer. 640×480 à 15 images/s. La capture passe par la pile vidéo de WebRTC, déjà embarquée (aucune bibliothèque caméra en plus, y compris pour lire le QR code). Le service du téléphone bébé déclare le type `camera` au démarrage si l'autorisation est accordée, sinon Android interdit d'ouvrir la caméra écran éteint.

**Parler au bébé (talk-back).** L'offre du parent prévoit toujours un canal audio dans les deux sens, mais sans piste : WebRTC n'ouvre pas le micro. Pendant l'appui sur « Parler », la piste micro est branchée (sans renégociation) et le son de la chambre est coupé chez le parent pour éviter l'écho. Le micro du parent n'est utilisé qu'écran allumé.

**Veilleuse.** Lumière plein écran sur le téléphone bébé (ambre par défaut, la couleur qui perturbe le moins le sommeil), luminosité réglable, pilotable par le parent. Android interdit d'afficher une activité depuis l'arrière-plan : la veilleuse n'apparaît que si l'application est ouverte sur le téléphone bébé, et le parent en est informé (`screenVisible`).

**Berceuses et bruits apaisants.** Synthétisés sur le téléphone (bruits blanc, rose, brun, vagues, battements de cœur, quatre mélodies traditionnelles du domaine public) : aucun fichier audio, aucun téléchargement, aucun droit d'auteur. Minuterie avec fondu de 10 s. La détection est en pause pendant la lecture (elle continue depuis l'[ADR 0018](0018-detection-pendant-berceuse.md)).

## Conséquences

- Le téléphone bébé joue un silence en continu dès qu'un parent écoute (canal de talk-back ouvert) : consommation négligeable sur un téléphone branché.
- Pas d'enregistrement ni de capture d'écran de la vidéo : rien n'est stocké.
