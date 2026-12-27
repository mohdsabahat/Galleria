#!/usr/bin/env bash
# Prints what CHANGELOG.md says about one version; fails when it says nothing. usage: tools/changelog.sh [version, default: the app's]
set -euo pipefail
version="${1:-$(sed -nE 's/.*versionName = "([^"]+)".*/\1/p' app/build.gradle.kts)}"
text=$(tr -d '\r' < CHANGELOG.md | awk -v v="$version" '/^## /{on = ($2 == v); next} on' | sed '/./,$!d')
[ -n "$text" ] || { echo "CHANGELOG.md has no section for $version." >&2; exit 1; }
printf '%s\n' "$text"
