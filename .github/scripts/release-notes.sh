#!/usr/bin/env bash
# Prints the release notes of the tag $1 (e.g. v0.5.0): its section of CHANGELOG.md, with links into
# the repository that also work on the release page. Fails if the section is missing, empty or still
# marked as unreleased, so a release can't go out without them.
# Usage: release-notes.sh <tag> [changelog] ; GITHUB_REPOSITORY is the owner/name for the links.
set -euo pipefail
tag="$1"
changelog="${2:-CHANGELOG.md}"
version="${tag#v}"
base="https://github.com/${GITHUB_REPOSITORY:-KaiFra/PA-Analyzer}/blob/$tag"

fail() { echo "::error title=Release notes::$1" >&2; exit 1; }

heading=$(grep -m1 -F "## [$version]" "$changelog" || true)
[ -n "$heading" ] || fail "$changelog has no section for $version."
case "$heading" in *unreleased*) fail "The section for $version in $changelog is still marked as unreleased: set its date before tagging." ;; esac

# From the heading to the next one, or to the link list at the end. Relative links get the tag's address.
notes=$(awk -v start="## [$version]" '
  index($0, start) == 1 { on = 1; next }
  on && (/^## \[/ || /^\[[0-9.]+\]: /) { exit }
  on { print }
' "$changelog" | sed -E "s#\]\(([^):]+)\)#](${base}/\1)#g" | sed -e '/./,$!d')
[ -n "$notes" ] || fail "The section for $version in $changelog is empty."
printf '%s\n' "$notes"
