#!/usr/bin/env bash
# Local HTTPS certificates for the three services.
# Same steps as https://github.com/brunorozendo/self-signed-certificate:
#   1. a CA (your own certificate authority), trusted once by your machine
#   2. one certificate per service, signed by that CA
# Run from the repo root:  ./certs/generate.sh
# Nothing generated here is committed (see .gitignore): every developer has their own CA.
#
# Keys are ECDSA P-384: accepted everywhere (browsers, Java, nginx, Keycloak)
# and the interim curve Mozilla recommends over P-256 (Dec 2026, post-quantum
# transition). Not Ed25519: browsers refuse Ed25519 server
# certificates (Chromium: ERR_SSL_VERSION_OR_CIPHER_MISMATCH).
set -euo pipefail
cd "$(dirname "$0")"

new_key() { openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-384 -out "$1"; }

if [ -f ca/ca.crt ]; then
  echo "== Step 1: CA already exists, keeping it (it is the one your machine trusts)"
else
  echo "== Step 1: CA: key + self-signed certificate (10 years, limited to *.brunorozendo.dev and localhost)"
  new_key ca/ca.pkcs8
  openssl req -batch -x509 -new -nodes -key ca/ca.pkcs8 -days 3650 \
    -config ca/certificate_signing_request.cnf -out ca/ca.crt
fi

for app in backend frontend auth; do
  echo "== Step 2: $app: key + signing request + certificate signed by the CA (825 days)"
  new_key "$app/$app.pkcs8"
  openssl req -batch -new -key "$app/$app.pkcs8" -out "$app/$app.csr" \
    -config "$app/certificate_signing_request.cnf"
  openssl x509 -req -in "$app/$app.csr" -CA ca/ca.crt -CAkey ca/ca.pkcs8 \
    -out "$app/$app.crt" -days 825 -extfile "$app/509_v3.cnf"
done

# Keycloak runs as a non-root user (uid 1000) inside its container, so it can't
# read a 600 key owned by you. This key only protects local.auth.brunorozendo.dev
# on your machine. The CA key (ca/ca.pkcs8) is the one that matters; it stays private.
chmod 644 auth/auth.pkcs8
chmod 600 ca/ca.pkcs8

echo "== Check: all certificates chain to the CA"
openssl verify -CAfile ca/ca.crt backend/backend.crt frontend/frontend.crt auth/auth.crt

cat <<EOF

Done. Last step, once per machine: trust the CA ($(pwd)/ca/ca.crt).
See README.md, section "Trust the local CA".
EOF
