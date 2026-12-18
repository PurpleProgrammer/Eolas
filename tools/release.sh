#!/bin/bash
# Publishes the current main as release v<VERSION> with the signed APK, without any extra branch.
# Usage: tools/release.sh /path/to/eolas.jks NOTES.md [--draft]
# Needs: build tools (see README), gh with access to PurpleProgrammer/Eolas.
set -e
cd "$(dirname "$0")/.."
KS=${1:?keystore}; NOTES=${2:?notes file}; DRAFT=false; [ "$3" = "--draft" ] && DRAFT=true
REPO=PurpleProgrammer/Eolas
VER=$(tr -d '[:space:]' < VERSION)
SHA=$(git rev-parse HEAD)
git fetch -q origin main
[ "$(git rev-parse origin/main)" = "$SHA" ] || { echo "Push main first (HEAD is not origin/main)" >&2; exit 1; }
./build.sh "$KS"
APK=dist/eolas-$VER.apk
ID=$(gh api -X POST repos/$REPO/releases -f tag_name="v$VER" -f target_commitish="$SHA" -f name="Eolas $VER" \
  -F body=@"$NOTES" -F draft=$DRAFT --jq .id)
gh api -X POST "https://uploads.github.com/repos/$REPO/releases/$ID/assets?name=eolas-$VER.apk" \
  -H "Content-Type: application/vnd.android.package-archive" --input "$APK" --jq .browser_download_url
rm -rf dist
echo "Release v$VER published (id $ID, draft=$DRAFT)"
