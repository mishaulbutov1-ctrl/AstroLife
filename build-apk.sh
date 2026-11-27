#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
if [[ -x ./gradlew ]]; then exec ./gradlew :app:assembleDebug; fi
command -v gradle >/dev/null || { echo 'Install Gradle 8.11.1, JDK 17 and Android SDK 36 first.'; exit 1; }
gradle :app:assembleDebug
