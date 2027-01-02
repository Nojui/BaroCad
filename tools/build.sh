#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${SDK:?Set SDK to Android SDK root}"
BT="${BT:-$SDK/build-tools/36.0.0}"
AJ="$SDK/platforms/android-36/android.jar"
export NDK="${NDK:-$SDK/ndk/28.2.13676358}"
if [[ ! -e out/arm/src/.libs/libredwg.a ]]; then bash tools/lib.sh; fi
bash tools/native.sh
rm -rf out/generated out/classes out/dex
mkdir -p out/{generated,classes,dex}
rm -rf out/assets out/module
cp -r assets out/assets
commit="${SOURCE_COMMIT:-}"
if [[ -n "$commit" && ! "$commit" =~ ^[0-9a-f]{40}$ ]]; then echo "Invalid source revision"; exit 1; fi
printf 'commit=%s\n' "$commit" >out/assets/release.properties
cp AndroidManifest.xml out/AndroidManifest.xml
preview=()
if [[ -z "$commit" ]]; then
  preview=(--rename-manifest-package kr.barocad.viewer.preview.v220)
  sed -i 's/android:label="바로도면"/android:label="바로도면 2.2 시험판"/' out/AndroidManifest.xml
fi
"$BT/aapt2" compile --dir res -o out/res.zip
"$BT/aapt2" link -o out/base.apk -I "$AJ" --manifest out/AndroidManifest.xml --java out/generated -A out/assets "${preview[@]}" out/res.zip
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -source 8 -target 8 -Xlint:-options -bootclasspath "$AJ:$BT/core-lambda-stubs.jar" -d out/classes $(find java out/generated -name '*.java')
"$BT/d8" --lib "$AJ" --min-api 28 --output out/dex $(find out/classes -name '*.class')
cp out/dex/classes.dex out/pack/
cp out/base.apk out/raw.apk
(cd out/pack;zip -q ../raw.apk classes.dex lib/arm64-v8a/libreadcad.so)
"$BT/zipalign" -P 16 -f 4 out/raw.apk out/aligned.apk
if [[ -n "${KEYSTORE:-}" ]]; then
 "$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass env:KEY_PASSWORD --out out/BaroCad.apk out/aligned.apk
 "$BT/apksigner" verify --verbose out/BaroCad.apk
else
 echo "Unsigned build is out/aligned.apk. Set KEYSTORE and KEY_PASSWORD for signing."
fi

if [[ -n "${BUNDLETOOL:-}" ]]; then
  "$BT/aapt2" link --proto-format -o out/base.proto.apk -I "$AJ" --manifest AndroidManifest.xml -A out/assets out/res.zip
  mkdir -p out/module/{manifest,dex}
  unzip -q out/base.proto.apk -d out/module
  mv out/module/AndroidManifest.xml out/module/manifest/
  cp out/dex/classes.dex out/module/dex/
  cp -r out/pack/lib out/module/
  rm -f out/base.zip
  (cd out/module && zip -qr ../base.zip .)
  java -jar "$BUNDLETOOL" build-bundle --modules=out/base.zip --output=out/BaroCad.aab --overwrite
  java -jar "$BUNDLETOOL" validate --bundle=out/BaroCad.aab
  if [[ -n "$commit" && -n "${KEYSTORE:-}" && -n "${KEY_ALIAS:-}" ]]; then
    java -m jdk.jartool/sun.security.tools.jarsigner.Main -keystore "$KEYSTORE" -storepass:env KEY_PASSWORD out/BaroCad.aab "$KEY_ALIAS"
    java -m jdk.jartool/sun.security.tools.jarsigner.Main -verify out/BaroCad.aab
  else
    echo "Unsigned bundle. Only publish from a verified public source revision with an upload key."
  fi
fi
