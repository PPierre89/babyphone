# ADR 0015 — Versions publiées automatiquement à chaque fusion

- Statut : accepté
- Date : 2026-12-11
- Complète : [ADR 0006](0006-versioning.md)

## Contexte

L'ADR 0006 faisait du tag `vX.Y.Z` la source unique de la version, mais le tag restait à poser à la main. Résultat : aucune version n'avait jamais été publiée, les APK circulaient en build debug (signés par une clé de poste, non pérennes) et rien n'indiquait quelle version tournait sur un téléphone. Le mainteneur travaille uniquement depuis le site GitHub.

La CI était aussi rouge sur toutes les PR Dependabot Android : Kotlin 2.5, KSP, Hilt, AGP 9 et Compose arrivaient dans des PR séparées alors qu'ils ne fonctionnent qu'ensemble.

## Décision

1. **Version calculée à chaque fusion sur `main`** par `scripts/next-version.sh`, d'après les titres des PR (déjà imposés au format Conventional Commits) : `feat` → mineure, `fix`/`sec`/`perf`/`revert` → corrective, `type!` ou `BREAKING CHANGE` → majeure (mineure tant qu'on est en 0.x), le reste (`docs`, `ci`, `chore`, `test`, `build`, `refactor`) → pas de version. Première version : 0.1.0. Le script est testé en CI (`scripts/next-version-test.sh`).
2. **Le workflow de release pose le tag lui-même** puis publie APK signé, image du NAS, paquet de déploiement et notes. Le tag reste la source de vérité (ADR 0006) ; un tag posé à la main (préversion `-rc.N`) est toujours publié, et le bouton *Run workflow* permet de forcer une version.
3. **Sans clé de signature configurée**, la version est publiée sans APK plutôt que d'échouer : le NAS reste à jour.
4. **Version affichée** en haut de l'application (`BuildConfig.VERSION_NAME`) et dans l'administration du NAS.
5. **Dépendances** : passage groupé à Gradle 9.9, AGP 9.5 (Kotlin intégré à AGP), Kotlin 2.5, Compose 2026.12, `compileSdk` 37.2. **Hilt est retiré** : il ne servait qu'à construire un seul ViewModel et bloquait Kotlin 2.5 (métadonnées non reconnues). Dependabot propose désormais une PR groupée par écosystème.

## Conséquences

- Fusionner une PR `feat:` ou `fix:` publie une version sans autre action ; le titre de la PR décide du numéro, la vérification du titre l'annonce avant la fusion.
- Les PR de dépendances (`chore(deps)`) ne publient rien seules ; un correctif de sécurité urgent se publie avec *Run workflow*.
- Les APK debug installés jusqu'ici ne peuvent pas être mis à jour par un APK de release (clés différentes) : désinstaller une fois, puis refaire l'appairage.
- `targetSdk` reste à 36 en attendant un essai des changements de comportement d'Android 17.
