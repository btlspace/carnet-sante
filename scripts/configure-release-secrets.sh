#!/usr/bin/env bash
# Run on your own computer after extracting the private signing archive.
set -euo pipefail
set +x
SIGNING_DIR="${1:?Usage: bash scripts/configure-release-secrets.sh /chemin/vers/signature-privee}"
test -r "$SIGNING_DIR/carnet-sante.jks"
test -r "$SIGNING_DIR/release-password.txt"
gh auth status
base64 < "$SIGNING_DIR/carnet-sante.jks" | gh secret set CARNET_KEYSTORE_BASE64 --env dev --repo btlspace/carnet-sante
gh secret set CARNET_STORE_PASSWORD --env dev --repo btlspace/carnet-sante < "$SIGNING_DIR/release-password.txt"
gh secret set CARNET_KEY_PASSWORD --env dev --repo btlspace/carnet-sante < "$SIGNING_DIR/release-password.txt"
printf '%s' carnet-sante | gh secret set CARNET_KEY_ALIAS --env dev --repo btlspace/carnet-sante
gh workflow run android.yml --ref main --repo btlspace/carnet-sante
printf '%s\n' 'Secrets configurés ; génération et publication release lancées.'
