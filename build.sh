#!/usr/bin/env bash
# Builds VoxCoach without Gradle: aapt -> javac -> dx -> zipalign -> apksigner
# Needs: JDK (8+), Android platform android.jar (API 23+), aapt, dx (dalvik-exchange), zipalign, apksigner, curl
# Debian/Ubuntu: apt install android-sdk-platform-23 aapt dalvik-exchange zipalign apksigner
set -euo pipefail
cd "$(dirname "$0")"
ANDROID_JAR="${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}"
DX="${DX:-$(command -v dalvik-exchange || command -v dx)}"
OUT=build
rm -rf "$OUT"; mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"

# Offline speech recognition: sherpa-onnx's prebuilt JNI + onnxruntime (Apache-2.0 / MIT), pinned and checked.
# Fetched once into .deps/ and lib/ (both git-ignored); the APK ships them under lib/<abi>/.
SHERPA_VER=2.0.3
SHERPA_SHA=2a30b222abae6d5cf544df4a1c27944279449c25dbb9c755097189cb45db1df0
# 64-bit ARM only: the target phone (Xiaomi K70) is arm64, and the 32-bit copy would add ~8 MB to the APK.
# On a phone without a matching library LocalAsr.libOk() is false and recognition falls back to system / cloud.
# Set ABIS="arm64-v8a armeabi-v7a" to ship both again.
ABIS="${ABIS:-arm64-v8a}"
need_libs=0
for abi in $ABIS; do
  for so in libonnxruntime.so libsherpa-onnx-jni.so; do [ -f "lib/$abi/$so" ] || need_libs=1; done
done
if [ $need_libs = 1 ]; then
  echo "[0/6] sherpa-onnx $SHERPA_VER native libraries"
  TB=".deps/sherpa-onnx-v$SHERPA_VER-android.tar.bz2"
  mkdir -p .deps
  if [ ! -f "$TB" ] || ! echo "$SHERPA_SHA  $TB" | sha256sum -c --status; then
    curl -fL --retry 3 -o "$TB.part" "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$SHERPA_VER/sherpa-onnx-v$SHERPA_VER-android.tar.bz2"
    mv "$TB.part" "$TB"
  fi
  echo "$SHERPA_SHA  $TB" | sha256sum -c --status || { echo "sherpa-onnx tarball checksum mismatch" >&2; exit 1; }
  rm -rf .deps/x && mkdir -p .deps/x
  tar xjf "$TB" -C .deps/x
  for abi in $ABIS; do
    mkdir -p "lib/$abi"
    cp ".deps/x/jniLibs/$abi/libonnxruntime.so" ".deps/x/jniLibs/$abi/libsherpa-onnx-jni.so" "lib/$abi/"
  done
  rm -rf .deps/x
fi

echo "[1/6] aapt: resources + R.java"
ASSETS=""; [ -d assets ] && ASSETS="-A assets"
aapt package -f -m -J "$OUT/gen" -M AndroidManifest.xml -S res $ASSETS -I "$ANDROID_JAR" -F "$OUT/res.apk" --min-sdk-version 23 --target-sdk-version 34

echo "[2/6] javac"
find src "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -nowarn \
  -bootclasspath "$ANDROID_JAR" -classpath "$ANDROID_JAR" -d "$OUT/classes" @"$OUT/sources.txt"

echo "[3/6] dex"
"$DX" --dex --min-sdk-version=23 --output="$OUT/dex/classes.dex" "$OUT/classes"

echo "[4/6] package"
cp "$OUT/res.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q ../unsigned.apk classes.dex)
for abi in $ABIS; do zip -q "$OUT/unsigned.apk" "lib/$abi/libonnxruntime.so" "lib/$abi/libsherpa-onnx-jni.so"; done

echo "[5/6] zipalign"
zipalign -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

echo "[6/6] sign"
KS=voxcoach.keystore
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -storepass voxcoach -keypass voxcoach -alias voxcoach \
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=VoxCoach, O=xyb, C=JP" >/dev/null 2>&1
fi
apksigner sign --ks "$KS" --ks-pass pass:voxcoach --key-pass pass:voxcoach --ks-key-alias voxcoach \
  --out VoxCoach.apk "$OUT/aligned.apk"
apksigner verify --print-certs VoxCoach.apk | head -3
ls -la VoxCoach.apk
