#!/usr/bin/env bash
# Create the release keystore and the git-ignored keystore.properties for this app.
# Usage: ./scripts/make-keystore.sh <app-name>
set -euo pipefail

APP_NAME="${1:-}"
if [ -z "$APP_NAME" ]; then
  echo "usage: $0 <app-name>   (e.g. $0 sweepr)" >&2
  exit 1
fi

cd "$(dirname "$0")/.."

if [ -f keystore.properties ]; then
  echo "keystore.properties already exists — refusing to overwrite." >&2
  exit 1
fi

STOREFILE="${APP_NAME}-release.keystore"
PASSWORD="${KEYSTORE_PASSWORD:-$(openssl rand -hex 12)}"

JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}"
export JAVA_HOME
KEYTOOL="$JAVA_HOME/bin/keytool"
[ -x "$KEYTOOL" ] || KEYTOOL="keytool"

"$KEYTOOL" -genkeypair -v \
  -keystore "$STOREFILE" \
  -alias "$APP_NAME" \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -storepass "$PASSWORD" -keypass "$PASSWORD" \
  -dname "CN=$APP_NAME, OU=Local, O=$APP_NAME, L=Local, S=Local, C=IN"

cat > keystore.properties <<EOF
storeFile=$STOREFILE
storePassword=$PASSWORD
keyAlias=$APP_NAME
keyPassword=$PASSWORD
EOF

chmod 600 keystore.properties "$STOREFILE" 2>/dev/null || true
echo "Created $STOREFILE and keystore.properties (git-ignored)."
