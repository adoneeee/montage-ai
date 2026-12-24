#!/usr/bin/env bash
# ---------------------------------------------------------------------------
# تحديث الإصدار وبناء الـ APK ثم رفعه إلى GitHub كـ Release
# الاستخدام: ./scripts/release.sh 1.0.1 "ملاحظات التحديث"
# يتطلب: GH_TOKEN أو `gh auth login`، و pnpm + Android SDK
# ---------------------------------------------------------------------------
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

VER="${1:?Usage: ./scripts/release.sh <version> [release notes]}"
NOTES="${2:-Montage AI v$VER}"
TAG="v$VER"

# تحديث رقم الإصدار في Manifest و build.sh
sed -i -E "s/android:versionName=\"[^\"]+\"/android:versionName=\"$VER\"/" android/AndroidManifest.xml
sed -i -E "s/VERSION_NAME=\"[^\"]+\"/VERSION_NAME=\"$VER\"/" android/build.sh

if [ -f android/AndroidManifest.xml ]; then
  CODE="$(grep -m1 'versionCode=' android/AndroidManifest.xml | sed -E 's/.*versionCode="([0-9]+)".*/\1/')"
  NEXT_CODE=$((CODE + 1))
  sed -i -E "s/android:versionCode=\"[0-9]+\"/android:versionCode=\"$NEXT_CODE\"/" android/AndroidManifest.xml
  sed -i -E "s/VERSION_CODE=\"[0-9]+\"/VERSION_CODE=\"$NEXT_CODE\"/" android/build.sh
fi

echo "==> بناء الويب والـ APK ($VER / code $NEXT_CODE)"
pnpm build
cp dist/index.html montage-ai.html
VERSION_CODE="$NEXT_CODE" VERSION_NAME="$VER" ./android/build.sh

echo "==> رفع التغييرات إلى GitHub"
git add -A
if ! git diff --cached --quiet; then
  git commit -m "release: $TAG"
fi
git tag -f "$TAG"
git push origin HEAD
git push origin "$TAG" --force

echo "==> إنشاء/تحديث Release $TAG"
if gh release view "$TAG" >/dev/null 2>&1; then
  gh release upload "$TAG" MontageAI.apk montage-ai.html --clobber
else
  gh release create "$TAG" MontageAI.apk montage-ai.html --title "Montage AI $TAG" --notes "$NOTES"
fi

echo "تم ✓  $TAG"
