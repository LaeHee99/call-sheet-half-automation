#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/.."

case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*) platform=windows; installer=exe ;;
  Darwin) platform=macos; installer=dmg ;;
  *) printf 'Build on Windows or macOS.\n' >&2; exit 1 ;;
esac

case "${1:-portable}" in
  portable) kind=app-image ;;
  installer) kind="$installer" ;;
  *) printf 'Usage: %s [portable|installer]\n' "$0" >&2; exit 2 ;;
esac

command -v jpackage >/dev/null || { printf 'Put JDK 17 jpackage on PATH.\n' >&2; exit 1; }
./gradlew test bootJar

input=build/package-input
destination="dist/$platform/$kind"
mkdir -p "$input" "$destination"
cp build/libs/half-auto-call-sheet.jar "$input/half-auto-call-sheet.jar"

jpackage --type "$kind" \
  --name HalfAutoCallSheet \
  --app-version 0.1.0 \
  --input "$input" \
  --main-jar half-auto-call-sheet.jar \
  --add-modules java.desktop,java.net.http,jdk.crypto.ec \
  --java-options '-Djava.awt.headless=false' \
  --arguments '--intake.desktop.enabled=true' \
  --dest "$destination"

printf 'Package: %s\n' "$destination"
