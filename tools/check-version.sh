#!/usr/bin/env bash
# Every merge to main raises versionName (x.y.z, y and z below 100). usage: tools/check-version.sh [commit main was at]
set -euo pipefail
base="${1:-origin/main}"
file=app/build.gradle.kts
git cat-file -e "$base:$file" 2>/dev/null || { echo "Nothing to compare with."; exit 0; }
name() { sed -nE 's/.*versionName = "([0-9]+\.[0-9]+\.[0-9]+)".*/\1/p'; }
old=$(git show "$base:$file" | name)
new=$(git show "HEAD:$file" | name)
if [ -z "$new" ] || [ "$old" = "$new" ] || [ "$(printf '%s\n%s\n' "$old" "$new" | sort -V | tail -1)" != "$new" ]; then
  echo "versionName must go up with every merge to main: main had $old, this has ${new:-none}." >&2
  exit 1
fi
echo "Version $old -> $new"
