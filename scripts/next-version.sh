#!/usr/bin/env bash
# Calcule la prochaine version du projet à partir des titres de PR fusionnés sur main
# (Conventional Commits, voir docs/adr/0015-versions-automatiques.md).
#
#   scripts/next-version.sh [auto|patch|minor|major]
#
# Écrit sur la sortie standard (et dans $GITHUB_OUTPUT en CI) :
#   previous=0.3.1   dernière version publiée (vide s'il n'y en a pas)
#   bump=minor       none, patch, minor ou major
#   version=0.4.0    vide si rien ne justifie une version
#
# Règles : « type! » ou « BREAKING CHANGE » → majeure ; feat → mineure ; fix, sec, perf, revert → correctif ;
# docs, test, build, ci, chore, refactor → pas de version. Tant que la version est 0.x, une rupture
# incrémente la mineure (ADR 0006). La première version publiée est 0.1.0.
set -euo pipefail

force="${1:-auto}"
case "$force" in auto|patch|minor|major) ;; *) echo "usage : $0 [auto|patch|minor|major]" >&2; exit 2 ;; esac

previous=$(git tag --list 'v[0-9]*.[0-9]*.[0-9]*' --merged HEAD --sort=-v:refname | grep -E '^v[0-9]+\.[0-9]+\.[0-9]+$' | head -1 || true)
range=HEAD
[ -n "$previous" ] && range="$previous..HEAD"

# Une ligne par changement : le sujet du commit, ou pour un commit de fusion le titre de la PR (1re ligne du corps).
titles=$(git log --format='%x1e%s%x1f%b' "$range" | awk 'BEGIN { RS = "\x1e"; FS = "\x1f" }
  NF == 0 { next }
  {
    subject = $1; body = $2
    if (subject ~ /^Merge (pull request|branch)/) { n = split(body, lines, "\n"); subject = ""; for (i = 1; i <= n; i++) if (lines[i] != "") { subject = lines[i]; break } }
    if (subject != "") print subject
    if (body ~ /(^|\n)BREAKING[ -]CHANGE:/) print "breaking!: BREAKING CHANGE"
  }')

bump=none
while IFS= read -r title; do
  [ -z "$title" ] && continue
  if [[ "$title" =~ ^[a-z]+(\([a-z0-9-]+\))?!: ]]; then bump=major; break; fi
  if [[ "$title" =~ ^feat(\([a-z0-9-]+\))?: ]]; then bump=minor; continue; fi
  if [[ "$title" =~ ^(fix|sec|perf|revert)(\([a-z0-9-]+\))?: ]] && [ "$bump" = none ]; then bump=patch; fi
done <<< "$titles"

[ "$force" != auto ] && bump="$force"

version=""
if [ "$bump" != none ]; then
  if [ -z "$previous" ]; then
    [ "$bump" = major ] && version=1.0.0 || version=0.1.0
  else
    IFS=. read -r major minor patch <<< "${previous#v}"
    # Avant la 1.0, une rupture incrémente la mineure.
    [ "$bump" = major ] && [ "$major" = 0 ] && [ "$force" = auto ] && bump=minor
    case "$bump" in
      major) version="$((major + 1)).0.0" ;;
      minor) version="$major.$((minor + 1)).0" ;;
      patch) version="$major.$minor.$((patch + 1))" ;;
    esac
  fi
fi

out="previous=${previous#v}
bump=$bump
version=$version"
echo "$out"
[ -n "${GITHUB_OUTPUT:-}" ] && echo "$out" >> "$GITHUB_OUTPUT"
exit 0
