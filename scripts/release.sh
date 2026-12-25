#!/usr/bin/env bash
# ---------------------------------------------------------------------------
# تحديث الإصدار وبناء APK الأصلي (Kotlin/Compose) ثم رفعه إلى GitHub كـ Release
# الاستخدام: ./scripts/release.sh 2.0.1 "ملاحظات التحديث"
# يتطلب: GH_TOKEN أو `gh auth login`، JDK 21، و Android SDK (platform 36)
# ---------------------------------------------------------------------------
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

VER="${1:?Usage: ./scripts/release.sh <version> [release notes]}"
NOTES="${2:-Montage AI v$VER}"
TAG="v$VER"
GRADLE="android-app/app/build.gradle.kts"

CUR_CODE="$(grep -m1 'versionCode = ' "$GRADLE" | sed -E 's/.*versionCode = ([0-9]+).*/\1/')"
NEXT_CODE=$((CUR_CODE + 1))
sed -i -E "s/versionCode = [0-9]+/versionCode = $NEXT_CODE/" "$GRADLE"
sed -i -E "s/versionName = \"[^\"]+\"/versionName = \"$VER\"/" "$GRADLE"

echo "==> بناء المشروع الأصلي ($VER / code $NEXT_CODE)"
(
  cd android-app
  ANDROID_HOME="${ANDROID_HOME:-/root/android-sdk}" \
  GRADLE_USER_HOME="${GRADLE_USER_HOME:-/root/.gradle-native}" \
  ./gradlew assembleRelease
)
cp android-app/app/build/outputs/apk/release/app-release.apk MontageAI.apk
echo "==> حجم APK: $(ls -lh MontageAI.apk | awk '{print $5}')"

echo "==> رفع التغييرات إلى GitHub"
git add -A
if ! git diff --cached --quiet; then
  git commit -m "release: $TAG (native Kotlin/Compose)"
fi
git tag -f "$TAG"
git push origin HEAD
git push origin "$TAG" --force

echo "==> إنشاء/تحديث Release $TAG"
if gh release view "$TAG" >/dev/null 2>&1; then
  gh release upload "$TAG" MontageAI.apk --clobber
else
  gh release create "$TAG" MontageAI.apk --title "Montage AI $TAG" --notes "$NOTES"
fi

echo "تم ✓  $TAG"
