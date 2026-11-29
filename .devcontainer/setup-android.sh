#!/usr/bin/env bash
# MobileHost — Codespaces/devcontainer Android SDK setup.
# Installs the SDK packages the build needs and accepts licenses.
set -euo pipefail

export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
mkdir -p "$ANDROID_HOME"

if ! command -v sdkmanager >/dev/null 2>&1; then
  echo "sdkmanager not on PATH — the devcontainer AndroidCmdLineTools feature should provide it."
  echo "ANDROID_HOME=$ANDROID_HOME"; ls "$ANDROID_HOME" || true
fi

yes | sdkmanager --licenses >/dev/null 2>&1 || true
sdkmanager "platform-tools" "platforms;android-34" "build-tools;34.0.0"

echo "sdk.dir=$ANDROID_HOME" > local.properties
echo "Android SDK ready at $ANDROID_HOME"
java -version
