#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
KEYSTORE_PATH="${KEYSTORE_PATH:-$ROOT_DIR/${ANDROID_MODULE:-app}/keystore.jks}"

fail() {
    echo "ERROR: $*" >&2
    exit 1
}

ROOT_PROJECT_NAME="$(
    sed -n 's/^rootProject\.name = "\(.*\)"/\1/p' \
        "$ROOT_DIR/settings.gradle.kts" 2>/dev/null | head -1
)"
[[ -n "$ROOT_PROJECT_NAME" ]] ||
    fail "rootProject.name is missing from $ROOT_DIR/settings.gradle.kts"

KEYSTORE_DNAME="${KEYSTORE_DNAME:-CN=${ROOT_PROJECT_NAME}, OU=Release, O=${ROOT_PROJECT_NAME}, L=Unknown, ST=Unknown, C=US}"

require_env() {
    local name="$1"
    [[ -n "${!name:-}" ]] || fail "$name is not set"
}

command -v keytool >/dev/null 2>&1 ||
    fail "keytool not found; run 'source .bin/env.sh' first"

require_env KEYSTORE_PASSWORD
require_env KEYSTORE_ENTRY_ALIAS
require_env KEYSTORE_ENTRY_PASSWORD

mkdir -p "$(dirname "$KEYSTORE_PATH")"
umask 077
rm -f "$KEYSTORE_PATH"

keytool -genkeypair \
    -keystore "$KEYSTORE_PATH" \
    -storetype JKS \
    -alias "$KEYSTORE_ENTRY_ALIAS" \
    -keyalg RSA \
    -keysize 2048 \
    -validity 10000 \
    -storepass "$KEYSTORE_PASSWORD" \
    -keypass "$KEYSTORE_ENTRY_PASSWORD" \
    -dname "$KEYSTORE_DNAME" \
    -noprompt >/dev/null

[[ -s "$KEYSTORE_PATH" ]] || fail "keytool did not create $KEYSTORE_PATH"
echo "Generated release keystore: $KEYSTORE_PATH"