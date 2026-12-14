# Publier une version

**Il n'y a rien à faire** : chaque fusion sur `main` d'une PR `feat:` ou `fix:` publie une nouvelle version en une quinzaine de minutes ([ADR 0015](adr/0015-versions-automatiques.md)). Le titre de la PR décide du numéro ; la vérification du titre l'annonce sur la PR avant la fusion (*À la fusion : version corrective*).

| Titre de la PR | Exemple | Version |
| --- | --- | --- |
| `fix:`, `sec:`, `perf:`, `revert:` | 0.3.1 → | 0.3.2 |
| `feat:` | 0.3.2 → | 0.4.0 |
| `feat!:` ou `fix!:` (incompatible) | 0.4.0 → | 0.5.0 tant qu'on est en 0.x, puis 2.0.0 → 3.0.0 |
| `docs:`, `ci:`, `chore:`, `test:`, `build:`, `refactor:` | | pas de version |

Plusieurs PR fusionnées depuis la dernière version comptent ensemble : la plus importante l'emporte. La première version publiée est 0.1.0.

## Ce que produit une version

| Livrable | Où |
| --- | --- |
| Tag `vX.Y.Z` sur `main` | Onglet *Code → Tags* |
| `babyphone-X.Y.Z.apk`, signé avec la clé de release, vérifié par `apksigner` | Page de la release GitHub |
| Image `ghcr.io/ppierre89/babyphone-signaling:X.Y.Z` (+ `X.Y`, `X` et `latest`), amd64 et arm64, avec SBOM | GitHub Container Registry |
| `babyphone-deploy-X.Y.Z.tar.gz` : le dossier `deploy/`, image déjà fixée sur `X.Y.Z` | Page de la release |
| `SHA256SUMS` et attestations de provenance (APK et image) | Page de la release, GitHub |
| Notes de version classées (nouveautés, correctifs, sécurité…) | Générées depuis les titres des PR |

La version installée s'affiche en haut de l'application (*Version X.Y.Z*) et dans l'administration du NAS.

## Depuis le site GitHub

- **Suivre une publication** : onglet **Actions** → workflow **Release**.
- **Forcer une version** (par exemple une mise à jour de dépendances urgente, qui seule ne publie rien) : **Actions** → **Release** → **Run workflow** → choisir `patch`, `minor` ou `major` → **Run workflow**. `major` depuis une 0.x publie la 1.0.0.
- **Préversion à tester** : **Releases** → **Draft a new release** → **Choose a tag**, saisir `v0.5.0-rc.1`, **Create new tag** sur `main` → cocher *Set as a pre-release* → **Publish release**. Le workflow complète la release.

## Mettre à jour les téléphones et le NAS

- **Téléphones** : télécharger `babyphone-X.Y.Z.apk` depuis la page de la release et l'installer par-dessus la version précédente, sur les deux téléphones. Les données et l'appairage sont conservés tant que la clé de signature ne change pas.
- **Premier passage d'un APK de test à un APK de release** : les clés sont différentes, Android refuse la mise à jour. Désinstaller l'application une fois sur chaque téléphone, installer la release, refaire l'appairage.
- **NAS** : voir [deploy/README.md](../deploy/README.md#mettre-à-jour). Le projet Docker suit par défaut `:0` (dernière version publiée) ; il peut aussi viser une version précise (`0.3.2`) ou une série (`0.3`, correctifs compris). `edge` (chaque fusion) est réservé aux essais.

### Image publique (une seule fois)

À la première publication, GitHub peut créer l'image en privé : le NAS ne pourrait pas la télécharger. Sur le site GitHub : votre profil → **Packages** → `babyphone-signaling` → **Package settings** → **Change visibility** → **Public**. L'image `edge` est la même : un seul réglage suffit pour toutes les versions.

## Verrous de publication (une seule fois)

Chaque fusion dans `main` peut produire un APK signé que les téléphones acceptent comme mise à jour. Deux réglages, sur le site GitHub, empêchent qu'une erreur ou un accès volé y suffise :

1. **Approbation avant signature** : *Settings → Environments → release* (créé au premier passage du workflow ; sinon **New environment** → `release`) → cocher **Required reviewers**, s'ajouter, **Save protection rules**. Les jobs `android` et `image` de `Release` attendent alors un clic sur **Review deployments → Approve and deploy** dans l'onglet *Actions*.
2. **Protection de `main`** : *Settings → Rules → Rulesets → New ruleset → New branch ruleset* → nom `main`, **Enforcement status : Active**, **Target branches : Add target → Include default branch**, puis cocher **Restrict deletions**, **Require a pull request before merging** (0 approbation requise : un seul mainteneur), **Require status checks to pass** avec `title` et `versions`, et **Block force pushes** → **Create**.

À activer aussi : *Settings → Code security → Dependabot security updates → Enable* (correctifs de sécurité proposés dès qu'une faille est publiée, sans attendre la PR hebdomadaire).

## Clé de signature (une seule fois)

Android n'accepte une mise à jour que si elle est signée avec la même clé que la version installée. **Perdre cette clé oblige à désinstaller l'app sur tous les téléphones** (et donc à refaire l'appairage). Tant que la clé n'est pas configurée, les versions sont publiées **sans APK** (le NAS est mis à jour quand même).

1. Obtenir une clé : un fichier `babyphone-release.jks` et ses valeurs (Claude peut la créer et vous la remettre, ou sur un poste avec Java : `keytool -genkeypair -v -keystore babyphone-release.jks -alias babyphone -keyalg EC -groupname secp256r1 -validity 10000 -dname "CN=Babyphone, O=Penpenic, C=FR"`, puis `base64 -w0 babyphone-release.jks`).
2. La sauvegarder dans le gestionnaire de mots de passe **et** sur un support hors ligne.
3. Sur le site GitHub : dépôt → **Settings** → **Secrets and variables** → **Actions** → **New repository secret**, quatre fois :

   | Name | Secret |
   | --- | --- |
   | `BABYPHONE_KEYSTORE_BASE64` | le fichier de clé encodé en base64 (une seule ligne) |
   | `BABYPHONE_KEYSTORE_PASSWORD` | mot de passe du fichier |
   | `BABYPHONE_KEY_ALIAS` | `babyphone` |
   | `BABYPHONE_KEY_PASSWORD` | mot de passe de la clé (le même que celui du fichier) |

4. Obtenir l'APK de la dernière version : **Actions** → **Release** → **Run workflow** → `auto`. Si aucune PR n'a été fusionnée depuis, la release existante est complétée avec l'APK ; sinon, une nouvelle version est publiée.
5. Supprimer les copies de travail de la clé (téléchargements, bureau). Elle ne doit jamais être commitée (`.gitignore` bloque les `.jks`).

## Annuler une version ratée

Sur le site GitHub : **Releases** → la version → **Delete** ; puis **Code** → **Tags** → le tag → **Delete**. Corriger, puis republier sous un **nouveau** numéro (fusion d'un `fix:`, ou **Run workflow** → `patch`) : un numéro déjà installé sur un téléphone ne doit jamais désigner un autre APK.
