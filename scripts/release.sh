#!/usr/bin/env bash
set -euo pipefail

VERSION="${1:-}"
NOTES="${2:-KruaAI update}"

if [[ -z "$VERSION" ]]; then
  echo "Usage: ./scripts/release.sh <version> [release_notes]"
  echo "Example: ./scripts/release.sh 1.0.1 \"เพิ่มเมนูอาหารใหม่\""
  exit 1
fi

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
APP_DIR="$ROOT_DIR/android-app"
GRADLE_BIN="${GRADLE_BIN:-/Users/macbookairschalermchai/.gradle/wrapper/dists/gradle-9.5.0-all/aca6g93cdtcf0oapcfka748qh/gradle-9.5.0/bin/gradle}"

echo "▶ Running unit tests & building KruaAI v${VERSION} APK..."
(cd "$APP_DIR" && "$GRADLE_BIN" testDebugUnitTest assembleDebug --no-daemon)

APK_SRC="$APP_DIR/app/build/outputs/apk/debug/app-debug.apk"
APK_OUT="/tmp/KruaAI-v${VERSION}.apk"
cp "$APK_SRC" "$APK_OUT"

TAG="v${VERSION}"
echo "▶ Pushing tag ${TAG} and publishing GitHub Release..."
cd "$ROOT_DIR"
git tag -f "$TAG"
git push -f origin "$TAG"
gh release create "$TAG" "$APK_OUT" \
  --title "KruaAI ${TAG}" \
  --notes "$NOTES" \
  --latest

echo "✅ Published KruaAI ${TAG} successfully!"
