#!/bin/bash
# Manual debug build (no Gradle plugin download needed).
# Community/CI can use ./gradlew assembleDebug instead.
set -e
set -o pipefail
cd "$(dirname "$0")"
TOOLS=${ANDROID_TOOLS:-$HOME/workspace/tools/android}
export JAVA_HOME=${JAVA_HOME:-$TOOLS/jdk17}
export PATH="$JAVA_HOME/bin:$PATH"
SDK=$TOOLS/sdk
BT=$SDK/build-tools/34.0.0
AJAR=$SDK/platforms/android-34/android.jar
OUT=build/manual
rm -rf $OUT && mkdir -p $OUT/res $OUT/classes
$BT/aapt2 compile --dir app/src/main/res -o $OUT/res.zip
sed 's|<manifest |<manifest package="com.beru.driveline" |' app/src/main/AndroidManifest.xml > $OUT/AndroidManifest.xml
$BT/aapt2 link -o $OUT/base.apk -I $AJAR --manifest $OUT/AndroidManifest.xml \
  --java $OUT/gen --min-sdk-version 23 --target-sdk-version 34 \
  --version-code 10 --version-name 0.5.1 -A app/src/main/assets $OUT/res.zip
mkdir -p $OUT/gen
# Compile failure MUST fail the build (a masked error once shipped an APK
# with no app classes that would not boot).
if ! $TOOLS/kotlinc/bin/kotlinc -classpath $AJAR -d $OUT/classes \
  $(find app/src/main/java $OUT/gen -name "*.kt" -o -name "*.java" 2>/dev/null); then
  echo "KOTLIN COMPILE FAILED" >&2; exit 1
fi
test -f $OUT/classes/com/beru/driveline/MainActivity.class || {
  echo "MainActivity.class missing after compile" >&2; exit 1; }
# compile generated R.java if present
if find $OUT/gen -name "*.java" | grep -q .; then
  javac -cp $AJAR -d $OUT/classes $(find $OUT/gen -name "*.java")
fi
$BT/d8 --min-api 23 --output $OUT/dex.zip \
  $(find $OUT/classes -name "*.class") $TOOLS/kotlinc/lib/kotlin-stdlib.jar
cd $OUT && unzip -o -q dex.zip && zip -q base.apk classes.dex && cd - >/dev/null
$BT/zipalign -f 4 $OUT/base.apk $OUT/aligned.apk
# Persistent signing key OUTSIDE the wiped build dir: a fresh key per build
# makes updates fail with signature mismatch on testers' units.
KEYSTORE=${DRIVELINE_KEYSTORE:-$HOME/workspace/tools/android/driveline-debug.keystore}
mkdir -p "$(dirname "$KEYSTORE")"
if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -keystore "$KEYSTORE" -storepass android -keypass android \
    -alias debug -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Driveline Debug,O=Driveline,C=IN" >/dev/null 2>&1
fi
mkdir -p app/build/outputs/apk/debug
$BT/apksigner sign --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android \
  --out app/build/outputs/apk/debug/app-debug.apk $OUT/aligned.apk
echo "APK: app/build/outputs/apk/debug/app-debug.apk"
