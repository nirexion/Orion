#!/usr/bin/env bash
set -euo pipefail

NEW_CODE="${1:-}"
NEW_NAME="${2:-}"
GRADLE_FILE="app/build.gradle.kts"

if [[ -z "$NEW_CODE" || -z "$NEW_NAME" ]]; then
  echo "Usage: $0 <versionCode> <versionName>" >&2
  echo "Example: $0 2 1.1.0" >&2
  exit 1
fi

if ! [[ "$NEW_CODE" =~ ^[1-9][0-9]*$ ]]; then
  echo "Error: versionCode must be a positive integer (>= 1)." >&2
  exit 1
fi

if ! [[ "$NEW_NAME" =~ ^[0-9]+\.[0-9]+(\.[0-9]+)?(-[a-zA-Z0-9._-]+)?$ ]]; then
  echo "Error: versionName must follow semver (e.g. 1.1.0)." >&2
  exit 1
fi

# Updates only versionCode and versionName without touching signingConfigs or buildTypes.
sed -i -E "s/(versionCode[[:space:]]*=[[:space:]]*)[0-9]+/\1${NEW_CODE}/" "$GRADLE_FILE"
sed -i -E "s/(versionName[[:space:]]*=[[:space:]]*)\"[^\"]+\"/\1\"${NEW_NAME}\"/" "$GRADLE_FILE"

echo "Updated ${GRADLE_FILE} -> versionCode=${NEW_CODE}, versionName=\"${NEW_NAME}\""
grep -nE 'versionCode|versionName' "$GRADLE_FILE"
