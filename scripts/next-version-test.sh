#!/usr/bin/env bash
# Tests de scripts/next-version.sh sur des dépôts git jetables.
set -euo pipefail
script="$(cd "$(dirname "$0")" && pwd)/next-version.sh"
failures=0

repo() {
  dir=$(mktemp -d)
  git -C "$dir" init -q -b main
  git -C "$dir" config user.email test@example.invalid
  git -C "$dir" config user.name test
  git -C "$dir" config commit.gpgsign false
  git -C "$dir" config tag.gpgsign false
  echo "$dir"
}
commit() { git -C "$1" commit -q --allow-empty -m "$2" ${3:+-m "$3"}; }

check() { # nom, dépôt, version attendue, [forçage]
  local got
  got=$(cd "$2" && "$script" "${4:-auto}" | sed -n 's/^version=//p')
  if [ "$got" = "$3" ]; then echo "ok   $1"; else echo "FAIL $1 : attendu « $3 », obtenu « $got »"; failures=$((failures + 1)); fi
}

r=$(repo); commit "$r" "chore: init"; check "rien à publier" "$r" ""
commit "$r" "fix: correctif"; check "première version" "$r" "0.1.0"
git -C "$r" tag v0.1.0
commit "$r" "docs: guide"; check "documentation seule" "$r" ""
commit "$r" "fix(android): écho"; check "correctif" "$r" "0.1.1"
commit "$r" "feat: indicateur de bruit"; check "nouveauté" "$r" "0.2.0"
commit "$r" "feat(protocole)!: nouveau format"; check "rupture avant 1.0" "$r" "0.2.0"
check "forcer un correctif" "$r" "0.1.1" patch
check "forcer la 1.0" "$r" "1.0.0" major
git -C "$r" tag v1.0.0
commit "$r" "fix: x" "BREAKING CHANGE: le serveur 0.x n'est plus compatible"; check "rupture après 1.0 (corps)" "$r" "2.0.0"
git -C "$r" tag v2.0.0
commit "$r" "Merge pull request #12 from x/y" "feat: fusion classique"; check "commit de fusion" "$r" "2.1.0"
git -C "$r" tag v2.1.0-rc.1
check "les préversions ne comptent pas" "$r" "2.1.0"
r=$(repo); commit "$r" "chore(deps): bump"; commit "$r" "ci: workflow"; check "dépendances seules" "$r" ""

[ "$failures" -eq 0 ] && echo "tous les tests passent" || { echo "$failures échec(s)"; exit 1; }
