#!/usr/bin/env bash
# Builds AUTopsy.apk with the Android SDK command line tools (no Gradle).
set -euo pipefail
BT="$ANDROID_HOME/build-tools/$(ls "$ANDROID_HOME/build-tools" | sort -V | tail -1)"
JAR="$ANDROID_HOME/platforms/$(ls "$ANDROID_HOME/platforms" | grep -E '^android-[0-9]+$' | sort -V | tail -1)/android.jar"
rm -rf out && mkdir -p out/classes out/test out/dex

PURE=$(ls src/io/github/autopsyobd/*.java | grep -v -e MainActivity -e BtLink -e BleLink -e CaptureService -e PdfPrintService -e PdfProvider -e PdfStore -e Probes -e BtProbe)
javac -d out/test $PURE test/*.java
java -cp out/test ObdTest
java -cp out/test ScanTest
java -cp out/test CaptureTest
java -cp out/test HwTestTest
java -cp out/test ProbeTest

javac --release 8 -classpath "$JAR" -d out/classes src/io/github/autopsyobd/*.java
"$BT/d8" --min-api 24 --lib "$JAR" --output out/dex $(find out/classes -name '*.class')
"$BT/aapt2" compile --dir res -o out/res.zip
"$BT/aapt2" link -o out/unsigned.apk -I "$JAR" --manifest AndroidManifest.xml out/res.zip \
  --min-sdk-version 24 --target-sdk-version 30 --version-code 6 --version-name 0.6
(cd out/dex && zip -q ../unsigned.apk classes.dex)
"$BT/zipalign" -f 4 out/unsigned.apk out/aligned.apk
# Throwaway test key: uninstall the old app before installing a newer build.
keytool -genkeypair -keystore out/test.keystore -storepass android -keypass android \
  -alias test -keyalg RSA -keysize 2048 -validity 365 -dname "CN=AUTopsy test"
"$BT/apksigner" sign --ks out/test.keystore --ks-pass pass:android --out out/AUTopsy.apk out/aligned.apk
"$BT/apksigner" verify out/AUTopsy.apk
echo "Built out/AUTopsy.apk"
