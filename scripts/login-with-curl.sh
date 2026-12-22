#!/usr/bin/env bash
# The whole login, step by step, with curl: what your browser does when you
# click "Sign in with Keycloak". Run it with the stack up:
#
#   ./scripts/login-with-curl.sh              (signs in as alice / alice)
#   KC_USER=bob KC_PASS=bob ./scripts/login-with-curl.sh
#
# curl keeps cookies in a jar file, like a browser, and checks every
# certificate against certs/ca/ca.crt (no -k / --insecure anywhere).
set -euo pipefail
cd "$(dirname "$0")/.."

FE=https://local.frontend.brunorozendo.dev:8631
BE=https://local.backend.brunorozendo.dev:9103
KC=https://local.auth.brunorozendo.dev:8443
KC_USER=${KC_USER:-alice}; KC_PASS=${KC_PASS:-alice}

JAR=$(mktemp); PAGE=$(mktemp); trap 'rm -f "$JAR" "$PAGE"' EXIT
C=(curl -sS --cacert certs/ca/ca.crt -b "$JAR" -c "$JAR")
param() { grep -oP "[?&]$1=\K[^&]+" <<<"$2" || true; }
cookie() { awk -v n="$1" '$6==n {print $7}' "$JAR"; }
step() { printf '\n\033[1m%s\033[0m\n' "$*"; }

step "0. Keycloak publishes its endpoints (the backend read this at startup)"
"${C[@]}" "$KC/realms/oauth2-example/.well-known/openid-configuration" \
  | grep -oE '"(issuer|authorization_endpoint|token_endpoint|jwks_uri)":"[^"]+"' | awk '!seen[$0]++' | sed 's/^/   /'

step "1. Click 'Sign in': GET $BE/oauth2/authorization/keycloak"
AUTH_URL=$("${C[@]}" -o /dev/null -w '%{redirect_url}' "$BE/oauth2/authorization/keycloak")
echo "   302 to Keycloak with:"
for p in response_type client_id scope redirect_uri state nonce code_challenge code_challenge_method; do
  printf '     %-22s %s\n' "$p" "$(param "$p" "$AUTH_URL" | cut -c1-60)"
done
echo "   (the code_verifier behind code_challenge stays in the backend's session: JSESSIONID cookie)"

step "2. Keycloak shows its login form"
"${C[@]}" -o "$PAGE" "$AUTH_URL"
ACTION=$(grep -oP 'id="kc-form-login"[^>]*action="\K[^"]+' "$PAGE" | sed 's/&amp;/\&/g')
[ -n "$ACTION" ] || { echo "   no login form found (is Keycloak up?)"; exit 1; }
echo "   form posts to ${ACTION%%\?*}"

step "3. Submit $KC_USER's password to Keycloak (only Keycloak ever sees it)"
CALLBACK=$("${C[@]}" -o /dev/null -w '%{redirect_url}' \
  --data-urlencode "username=$KC_USER" --data-urlencode "password=$KC_PASS" "$ACTION")
[ -n "$CALLBACK" ] || { echo "   no redirect: wrong username or password?"; exit 1; }
echo "   302 back to ${CALLBACK%%\?*}"
echo "     code   $(param code "$CALLBACK" | cut -c1-40)...  (one-time, short-lived)"
echo "     state  $(param state "$CALLBACK")  (same as in step 1: checked by the backend)"

step "4. The browser follows it to the backend's callback"
echo "   Behind the scenes the backend POSTs code + code_verifier + client_secret"
echo "   to Keycloak's token endpoint, gets the ID token, and verifies it."
HDRS=$("${C[@]}" -D - -o /dev/null "$CALLBACK")
echo "   $(grep -i '^location:' <<<"$HDRS" | tr -d '\r')"
grep -i '^set-cookie: \(AUTH\|REFRESH\)_TOKEN' <<<"$HDRS" | tr -d '\r' \
  | sed -E 's/^[Ss]et-[Cc]ookie: ([^=]+)=[^;]*/   Set-Cookie: \1=<jwt>/; s/Expires=[^;]*; //'

step "5. What's inside the app's access token (the payload of the JWT)"
cookie AUTH_TOKEN | cut -d. -f2 | tr '_-' '/+' | { b=$(cat); while [ $(( ${#b} % 4 )) -ne 0 ]; do b="$b="; done; echo "$b"; } \
  | base64 -d 2>/dev/null | sed 's/^/   /'; echo

step "6. The dashboard asks who you are: GET $BE/api/auth/user (with the cookie)"
echo "   $("${C[@]}" -H "Origin: $FE" "$BE/api/auth/user")"

step "7. 'Refresh Now': POST $BE/api/auth/session/refresh (sends REFRESH_TOKEN)"
echo "   $("${C[@]}" -X POST -H "Origin: $FE" "$BE/api/auth/session/refresh")  + new cookies"

step "8. 'Logout': POST $BE/api/auth/logout, then try the API again (same cookie jar)"
"${C[@]}" -o /dev/null -X POST -H "Origin: $FE" "$BE/api/auth/logout"
echo "   cookies left for the backend: $(awk '$1 ~ /local.backend/ {print $6}' "$JAR" | tr '\n' ' ')"
AFTER=$("${C[@]}" -o /dev/null -w '%{http_code}' "$BE/api/auth/user")
echo "   /api/auth/user now answers $AFTER (401 = logged out)"
[ "$AFTER" = 401 ] || { echo "   UNEXPECTED: still logged in after logout"; exit 1; }
