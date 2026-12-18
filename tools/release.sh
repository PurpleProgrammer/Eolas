#!/bin/bash
# Publishes the current main as release v<VERSION> with the signed APK. No extra branch:
# the APK travels in a helper tag "apk-v<VERSION>" on a commit outside all branches;
# .github/workflows/release.yml turns it into the release and deletes the helper tag.
# Usage: tools/release.sh /path/to/eolas.jks NOTES.md
set -e
cd "$(dirname "$0")/.."
KS=${1:?keystore}; NOTES=${2:?notes file}
VER=$(tr -d '[:space:]' < VERSION)
git fetch -q origin main
SHA=$(git rev-parse HEAD)
[ "$(git rev-parse origin/main)" = "$SHA" ] || { echo "Push main first (HEAD is not origin/main)" >&2; exit 1; }
./build.sh "$KS"
cp "$NOTES" dist/NOTES.md
echo "$SHA" > dist/TARGET
TMPIDX=$(mktemp); trap 'rm -f "$TMPIDX"' EXIT
export GIT_INDEX_FILE=$TMPIDX
git read-tree HEAD
git add -f dist/eolas-$VER.apk dist/NOTES.md dist/TARGET
TREE=$(git write-tree)
unset GIT_INDEX_FILE
C=$(git commit-tree "$TREE" -p "$SHA" -m "Eolas $VER (release package)")
git tag -f "apk-v$VER" "$C"
git push -q origin "refs/tags/apk-v$VER"
git tag -d "apk-v$VER" >/dev/null
rm -rf dist
echo "Pushed apk-v$VER; the workflow creates release v$VER in about 10 seconds."
