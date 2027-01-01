#!/usr/bin/env bash
# Stops unless the APK is Teldra, has the expected version and is signed with Teldra's own key.
# Usage: check-apk.sh <apk> <versionName> <versionCode>
set -euo pipefail

APK="$1"; NAME="$2"; CODE="$3"
# Public fingerprint of the certificate of every published APK. Android refuses an update signed with another key.
CERT=b5fc013f51df601860e5d1e3cc3c831c0254bad72558f3f7cce5dc39ea3e3e53
PACKAGE=io.github.brunoricardobento.teldra
fail() { echo "::error::$1"; exit 1; }

TOOLS="$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n 1)"
CERTS="$("$TOOLS/apksigner" verify --print-certs "$APK")" || fail "The APK signature is not valid."
FOUND="$(printf '%s\n' "$CERTS" | sed -n 's/.*certificate SHA-256 digest: *//p' | sort -u)"
[ "$FOUND" = "$CERT" ] || fail "The APK is not signed with Teldra's own key."

BADGING="$("$TOOLS/aapt2" dump badging "$APK")"
LINE="$(printf '%s\n' "$BADGING" | sed -n '/^package: /{p;q;}')"
[[ "$LINE" == *"name='$PACKAGE'"* ]] || fail "Unexpected package: $LINE"
[[ "$LINE" == *"versionCode='$CODE'"* ]] || fail "Unexpected versionCode: $LINE"
[[ "$LINE" == *"versionName='$NAME'"* ]] || fail "Unexpected versionName: $LINE"
echo "APK checked: $NAME ($CODE), Teldra's own key"
