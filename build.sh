#!/bin/bash
set -e
ROOT=/workspace/jigsaw/android
SDK=/workspace/android/sdk
BT=$SDK/build-tools/34.0.0
AJ=$SDK/platforms/android-34/android.jar
export JAVA_HOME=/workspace/android/jdk17
export PATH=$JAVA_HOME/bin:$PATH
KC=/workspace/android/kt/kotlinc/bin/kotlinc
OUT=$ROOT/build
# signing password lives in keystore.properties (gitignored) or the environment
if [ -f "$ROOT/keystore.properties" ]; then . "$ROOT/keystore.properties"; fi
: "${KS_PASS:?KS_PASS missing - create keystore.properties with KS_PASS=... }"
rm -rf $OUT && mkdir -p $OUT/compiled $OUT/classes $OUT/dex $OUT/gen
cd $ROOT/app/src/main
$BT/aapt2 compile --dir res -o $OUT/compiled/res.zip
$BT/aapt2 link -o $OUT/base.apk -I $AJ --manifest AndroidManifest.xml -A assets \
  --java $OUT/gen --min-sdk-version 24 --target-sdk-version 34 $OUT/compiled/res.zip
$KC -classpath $AJ -nowarn -d $OUT/classes kotlin/com/novyra/bazl/*.kt 2>&1 | grep -v '^warning:' || true
javac -classpath $AJ -d $OUT/classes $(find $OUT/gen -name '*.java') 2>&1 | tail -2 || true
$BT/d8 --lib $AJ --min-api 24 --output $OUT/dex $(find $OUT/classes -name '*.class') /workspace/android/kt/kotlinc/lib/kotlin-stdlib.jar
cd $OUT && cp base.apk app-unsigned.apk && zip -q -j app-unsigned.apk dex/classes.dex
$BT/zipalign -f 4 app-unsigned.apk app-aligned.apk
if [ ! -f $ROOT/keystore.jks ]; then
  keytool -genkeypair -keystore $ROOT/keystore.jks -storepass "$KS_PASS" -keypass "$KS_PASS" -alias bazl \
    -keyalg RSA -keysize 2048 -validity 12000 -dname "CN=Novyra, O=Novyra, C=TR" >/dev/null 2>&1
fi
$BT/apksigner sign --ks $ROOT/keystore.jks --ks-pass pass:"$KS_PASS" --key-pass pass:"$KS_PASS" \
  --out $ROOT/bazl.apk app-aligned.apk
$BT/apksigner verify $ROOT/bazl.apk && ls -la $ROOT/bazl.apk
