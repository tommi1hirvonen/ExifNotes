#!/usr/bin/env bash
set -euo pipefail

PACKAGE_NAME="com.tommihirvonen.exifnotes"
MAIN_ACTIVITY="$PACKAGE_NAME/.MainActivity"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
DB_PATH="$REPO_ROOT/data/build/demo/exifnotes-demo.db"
PICTURES_DIR="$REPO_ROOT/demo/pictures"
PICTURES_ZIP_PATH="$REPO_ROOT/data/build/demo/exifnotes-demo-pictures.zip"

SKIP_BUILD=false
PUSH_ONLY=false
SERIAL=""

usage() {
  cat <<EOF
Usage: $(basename "$0") [--skip-build] [--push-only] [--serial <id>]

Options:
  --skip-build   Reuse existing data/build/demo/exifnotes-demo.db without running Gradle
  --push-only    Push to /sdcard/Download/exifnotes-demo.db for in-app Settings -> Import database
  --serial <id>  Target a specific emulator/device serial from 'adb devices'
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --skip-build) SKIP_BUILD=true; shift ;;
    --push-only) PUSH_ONLY=true; shift ;;
    --serial) SERIAL="${2:-}"; shift 2 ;;
    -h|--help) usage; exit 0 ;;
    *) echo "Unknown option: $1" >&2; usage; exit 1 ;;
  esac
done

if [[ "$SKIP_BUILD" == false ]]; then
  echo "Generating demo database..."
  (cd "$REPO_ROOT" && ./gradlew :data:generateDemoDatabase)
fi

if [[ ! -f "$DB_PATH" ]]; then
  echo "Demo database not found at '$DB_PATH'. Run without --skip-build to generate it." >&2
  exit 1
fi

resolve_adb() {
  if command -v adb >/dev/null 2>&1; then
    command -v adb
    return 0
  fi

  local candidates=()
  [[ -n "${ANDROID_HOME:-}" ]] && candidates+=("$ANDROID_HOME")
  [[ -n "${ANDROID_SDK_ROOT:-}" ]] && candidates+=("$ANDROID_SDK_ROOT")

  local local_props="$REPO_ROOT/local.properties"
  if [[ -f "$local_props" ]]; then
    local sdk_line
    sdk_line="$(grep -E '^sdk\.dir=' "$local_props" | head -n 1 || true)"
    if [[ -n "$sdk_line" ]]; then
      local raw_dir="${sdk_line#sdk.dir=}"
      raw_dir="${raw_dir//\\:/:}"
      raw_dir="${raw_dir//\\\\/\\}"
      candidates+=("$raw_dir")
    fi
  fi

  candidates+=("$HOME/Library/Android/sdk" "$HOME/Android/Sdk")

  for sdk in "${candidates[@]}"; do
    if [[ -x "$sdk/platform-tools/adb" ]]; then
      echo "$sdk/platform-tools/adb"
      return 0
    fi
    if [[ -x "$sdk/platform-tools/adb.exe" ]]; then
      echo "$sdk/platform-tools/adb.exe"
      return 0
    fi
  done

  echo "adb was not found on PATH, ANDROID_HOME, ANDROID_SDK_ROOT, local.properties (sdk.dir), or default Android SDK path." >&2
  return 1
}

ADB_PATH="$(resolve_adb)"
ADB=("$ADB_PATH")
if [[ -n "$SERIAL" ]]; then
  ADB+=(-s "$SERIAL")
fi

if ! "${ADB[@]}" devices | grep -q $'\tdevice$'; then
  echo "No connected Android emulator or device found. Start an emulator or pass --serial <id>." >&2
  exit 1
fi

if [[ "$PUSH_ONLY" == true ]]; then
  TARGET_PATH="/sdcard/Download/exifnotes-demo.db"
  echo "Pushing demo database to $TARGET_PATH..."
  "${ADB[@]}" push "$DB_PATH" "$TARGET_PATH"

  if [[ -d "$PICTURES_DIR" ]] && compgen -G "$PICTURES_DIR/*.jpg" >/dev/null; then
    if command -v zip >/dev/null 2>&1; then
      rm -f "$PICTURES_ZIP_PATH"
      (cd "$PICTURES_DIR" && zip -j "$PICTURES_ZIP_PATH" ./*.jpg >/dev/null)
      TARGET_ZIP="/sdcard/Download/exifnotes-demo-pictures.zip"
      echo "Pushing demo complementary pictures zip to $TARGET_ZIP..."
      "${ADB[@]}" push "$PICTURES_ZIP_PATH" "$TARGET_ZIP"
    else
      echo "Warning: 'zip' not found on PATH; skipping complementary pictures zip." >&2
    fi
  fi

  echo ""
  echo "Done! Open Exif Notes -> Settings:"
  echo "  1. Import database -> select exifnotes-demo.db from Downloads."
  echo "  2. Import complementary pictures -> select exifnotes-demo-pictures.zip from Downloads."
  exit 0
fi

echo "Replacing app database for $PACKAGE_NAME (debuggable build required)..."
"${ADB[@]}" shell am force-stop "$PACKAGE_NAME"
"${ADB[@]}" push "$DB_PATH" /data/local/tmp/filmnotes.db
if ! "${ADB[@]}" shell "run-as $PACKAGE_NAME sh -c 'mkdir -p databases && rm -f databases/filmnotes.db-wal databases/filmnotes.db-shm databases/filmnotes.db-journal && cp /data/local/tmp/filmnotes.db databases/filmnotes.db'"; then
  "${ADB[@]}" shell rm -f /data/local/tmp/filmnotes.db >/dev/null 2>&1 || true
  echo "Failed to copy database using run-as. Make sure a debuggable build of $PACKAGE_NAME is installed, or use --push-only for release builds." >&2
  exit 1
fi
"${ADB[@]}" shell rm -f /data/local/tmp/filmnotes.db >/dev/null 2>&1 || true

if [[ -d "$PICTURES_DIR" ]] && compgen -G "$PICTURES_DIR/*.jpg" >/dev/null; then
  DEVICE_PICTURES_DIR="/sdcard/Android/data/$PACKAGE_NAME/files/Pictures"
  echo "Pushing complementary pictures to $DEVICE_PICTURES_DIR..."
  if "${ADB[@]}" shell mkdir -p "$DEVICE_PICTURES_DIR"; then
    for jpg in "$PICTURES_DIR"/*.jpg; do
      "${ADB[@]}" push "$jpg" "$DEVICE_PICTURES_DIR/$(basename "$jpg")"
    done
  else
    echo "Warning: Could not create $DEVICE_PICTURES_DIR; skipping pictures push." >&2
  fi
fi

"${ADB[@]}" shell am start -n "$MAIN_ACTIVITY"
echo "Demo database loaded and $PACKAGE_NAME launched."
