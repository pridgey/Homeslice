#!/usr/bin/env bash
# One-time: create Homeslice's signing key and give it to GitHub Actions.
# Every build must be signed with this same key, or a new APK won't install over the old one.
# Keep a backup of the key folder.
set -euo pipefail

REPO="${REPO:-pridgey/Homeslice}"
DIR="${DIR:-$HOME/.android/homeslice-signing}"
KEYTOOL="${KEYTOOL:-keytool}"

mkdir -p "$DIR" && chmod 700 "$DIR"
if [[ -f "$DIR/homeslice.jks" ]]; then
  echo "Using the existing key in $DIR"
  PW=$(sed -n 's/^storePassword=//p' "$DIR/homeslice-signing.properties")
else
  PW=$(openssl rand -base64 30 | tr -dc 'A-Za-z0-9' | head -c 32)
  "$KEYTOOL" -genkeypair -keystore "$DIR/homeslice.jks" -storetype PKCS12 -alias homeslice \
    -keyalg RSA -keysize 4096 -validity 36500 -storepass "$PW" -keypass "$PW" -dname "CN=Homeslice"
  # Read by app/build.gradle.kts for local builds, so they can update CI installs too.
  printf 'storeFile=%s/homeslice.jks\nstorePassword=%s\nkeyAlias=homeslice\nkeyPassword=%s\n' \
    "$DIR" "$PW" "$PW" > "$DIR/homeslice-signing.properties"
  chmod 600 "$DIR/homeslice.jks" "$DIR/homeslice-signing.properties"
  echo "Created $DIR/homeslice.jks"
fi

base64 -w0 "$DIR/homeslice.jks" | gh secret set SIGNING_KEYSTORE_B64 -R "$REPO"
gh secret set SIGNING_STORE_PASSWORD -R "$REPO" --body "$PW"
gh secret set SIGNING_KEY_PASSWORD -R "$REPO" --body "$PW"
gh secret set SIGNING_KEY_ALIAS -R "$REPO" --body "homeslice"
echo "Secrets set on $REPO:"
gh secret list -R "$REPO"
