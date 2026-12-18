#!/bin/bash
# Baut Eolas als signierte APK. Aufruf: ./build.sh [Keystore]
# Version steht in VERSION (x.y.z), der Versionscode wird daraus berechnet (x*10000+y*100+z).
# Ohne Keystore wird ./eolas.jks angelegt – den Schlüssel NIE ins Repo legen und gut aufbewahren,
# sonst lassen sich spätere Versionen nicht als Update installieren.
set -e
cd "$(dirname "$0")"
SDK=/usr/lib/android-sdk/platforms/android-23/android.jar
ZX=/usr/share/java/core.jar
KS=${1:-eolas.jks}
PASS=${EOLAS_KS_PASS:-eolas-key}
VER=$(tr -d '[:space:]' < VERSION)
IFS=. read -r MA MI PA <<< "$VER"
CODE=$((MA * 10000 + MI * 100 + PA))
B=build; rm -rf $B && mkdir -p $B/gen $B/classes dist
[ -f "$KS" ] || keytool -genkeypair -keystore "$KS" -alias eolas -keyalg RSA -keysize 2048 -validity 10000 \
  -storepass "$PASS" -keypass "$PASS" -dname "CN=Eolas" 2>/dev/null
sed -e "s/@CODE@/$CODE/" -e "s/@VER@/$VER/" AndroidManifest.xml > $B/AndroidManifest.xml
aapt package -f -m -M $B/AndroidManifest.xml -S res -I $SDK -J $B/gen -F $B/unaligned.apk
javac -nowarn -encoding UTF-8 -source 8 -target 8 -bootclasspath $SDK -classpath $ZX -d $B/classes \
  $B/gen/ch/homebrew/eolas/R.java src/ch/homebrew/eolas/*.java 2> $B/javac.log || { grep -v "^Picked up" $B/javac.log; echo "FEHLER: Kompilieren fehlgeschlagen" >&2; exit 1; }
dalvik-exchange --dex --output=$B/classes.dex $B/classes $ZX
(cd $B && aapt add -f unaligned.apk classes.dex >/dev/null)
zipalign -f 4 $B/unaligned.apk $B/aligned.apk
rm -f dist/eolas-*.apk
apksigner sign --ks "$KS" --ks-key-alias eolas --ks-pass pass:"$PASS" --key-pass pass:"$PASS" --out dist/eolas-$VER.apk $B/aligned.apk
rm -f dist/*.idsig; rm -rf $B
ls -la dist/eolas-$VER.apk
