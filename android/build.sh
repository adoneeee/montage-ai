#!/usr/bin/env bash
# ---------------------------------------------------------------------------
# بناء Montage AI كملف APK بدون Gradle (aapt2 + javac + d8 + zipalign + apksigner)
#
#   ./build.sh              # يبني تطبيق الويب ثم الـ APK
#   SKIP_WEB=1 ./build.sh   # يستخدم dist/index.html الموجود مسبقاً
#
# المتطلبات: JDK 17+، build-tools 34، platform android-34
#   SDK="${ANDROID_SDK:-/root/android-sdk}"  (بدّل المتغيرين حسب جهازك)
# ---------------------------------------------------------------------------
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_SDK:-/root/android-sdk}"
BT="${BUILD_TOOLS:-$SDK/android-14}"
ANDROID_JAR="${PLATFORM_JAR:-$SDK/android-34/android.jar}"
OUT="$ROOT/build"
APK_OUT="${APK_OUT:-$ROOT/../MontageAI.apk}"
KS_DIR="$ROOT/keystore"
KS="$KS_DIR/montage-release.keystore"
KS_PASS="montage2025"
KS_ALIAS="montage"
VERSION_CODE="${VERSION_CODE:-1}"
VERSION_NAME="${VERSION_NAME:-1.0.0}"

for f in "$BT/aapt2" "$BT/d8" "$BT/apksigner" "$BT/zipalign" "$ANDROID_JAR"; do
  if [ ! -e "$f" ]; then echo "خطأ: لم يُعثر على $f — اضبط ANDROID_SDK/BUILD_TOOLS/PLATFORM_JAR"; exit 1; fi
done

echo "==> 1/7 بناء تطبيق الويب (Vite)"
if [ "${SKIP_WEB:-0}" != "1" ]; then
  (cd "$ROOT/.." && pnpm build)
fi

echo "==> 2/7 تجهيز الأصول (index.html + الخطوط)"
rm -rf "$OUT"
mkdir -p "$OUT/assets" "$OUT/res-compiled" "$OUT/gen" "$OUT/classes" "$OUT/dex"
cp "$ROOT/../dist/index.html" "$OUT/assets/index.html"
if [ -d "$ROOT/../public/fonts" ]; then cp -r "$ROOT/../public/fonts" "$OUT/assets/fonts"; fi

echo "==> 3/7 تجميع الموارد (aapt2)"
"$BT/aapt2" compile --dir "$ROOT/res" -o "$OUT/res-compiled/res.zip"
"$BT/aapt2" link -o "$OUT/base-unsigned.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$ROOT/AndroidManifest.xml" \
  -A "$OUT/assets" \
  --java "$OUT/gen" \
  --min-sdk-version 24 --target-sdk-version 34 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
  "$OUT/res-compiled/res.zip"

echo "==> 4/7 ترجمة جافا (javac)"
find "$OUT/gen" "$ROOT/src" -name '*.java' > "$OUT/sources.txt"
javac -nowarn -source 8 -target 8 -encoding UTF-8 \
  -bootclasspath "$ANDROID_JAR" -classpath "$ANDROID_JAR" \
  -d "$OUT/classes" @"$OUT/sources.txt"

echo "==> 5/7 توليد classes.dex (d8)"
"$BT/d8" --lib "$ANDROID_JAR" --min-api 24 --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
(cd "$OUT/dex" && zip -q -u "$OUT/base-unsigned.apk" classes.dex)

echo "==> 6/7 محاذاة (zipalign)"
"$BT/zipalign" -f -p 4 "$OUT/base-unsigned.apk" "$OUT/base-aligned.apk"

echo "==> 7/7 توقيع (apksigner)"
mkdir -p "$KS_DIR"
if [ ! -f "$KS" ]; then
  echo "    إنشاء مفتاح التوقيع لأول مرة: $KS"
  keytool -genkeypair -keystore "$KS" -alias "$KS_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$KS_PASS" -keypass "$KS_PASS" \
    -dname "CN=Montage AI, OU=Studio, O=Montage AI, L=Baghdad, C=IQ" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks "$KS" --ks-key-alias "$KS_ALIAS" --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --out "$APK_OUT" "$OUT/base-aligned.apk"

echo "==> التحقق"
"$BT/apksigner" verify --verbose "$APK_OUT" | head -6
ls -lh "$APK_OUT"
echo "تم ✓"
