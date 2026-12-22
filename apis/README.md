# Bruno collection: the OAuth2 flow, request by request

A [Bruno](https://www.usebruno.com/) collection that runs the whole OAuth2 / OpenID Connect flow of this repo as plain HTTP requests, with tests that check every step. It uses the [OpenCollection YAML](https://docs.usebruno.com/opencollection-yaml/overview) format (Bruno's default; one `.yml` file per request).

## Run it

Start the stack first (`docker compose up` in the repo root, see the [main README](../README.md)).

**Desktop app**

1. **Open Collection** → select this `apis/` folder.
2. Pick the environment **local** (top right).
3. **Preferences → General → Use Custom CA Certificate** → choose `certs/ca/ca.crt`. Bruno has its own trust store, so trusting the CA on your machine isn't enough.
4. Keep **Preferences → General → Store Cookies automatically** on. The flow lives on cookies.
5. Right-click a folder → **Run**, or open a request and send it. Each request's **Docs** tab explains the step, and **Tests** shows what was checked.

**Command line** (Node.js 20+, nothing to install)

```bash
cd apis
npx @usebruno/cli@4.4.0 run --env local --cacert ../certs/ca/ca.crt                            # everything
npx @usebruno/cli@4.4.0 run 2-login-through-the-app --env local --cacert ../certs/ca/ca.crt    # one folder
```

Expected: `Requests 26 (26 Passed)`, `Tests 65/65`.

## What's inside

Each folder starts like a fresh browser (it forgets Keycloak's cookies), so any folder runs on its own, in any order.

### 1 - OAuth2 with Keycloak: Bruno is the client

Bruno does the client's job itself, so every parameter is visible.

| # | Request | What it shows |
|---|---|---|
| 01 | Discovery | All endpoints come from `/.well-known/openid-configuration` |
| 02 | Authorize (PKCE) | `code_verifier` → `code_challenge`, `state`, `nonce`; Keycloak's login form |
| 03 | Sign in at Keycloak | Password in, code out; `state` comes back unchanged |
| 04 | Exchange the code for tokens | code + `code_verifier` + `client_secret` → ID, access and refresh tokens; the ID token checks (`iss`, `aud`, `nonce`, `exp`) |
| 05 | Userinfo | Calling an API with `Authorization: Bearer` |
| 06 | Keys (JWKS) | Which public key signed the ID token (`kid`, `RS256`) |
| 07 | Introspect | Asking Keycloak whether a token is still active |
| 08 | Refresh | New tokens without the password, with rotation |
| 09 | Log out at Keycloak | RP-initiated logout ends the SSO session |
| 10 | After logout | The refresh token is refused; the access token is still a valid JWT, but introspection says `active: false` |

The redirect URI is the backend's callback (the only one registered), but Bruno never follows it: it reads the code from the `Location` header.

### 2 - Login through the app: the backend is the client

Bruno behaves like the browser: it follows the redirects one by one and keeps the cookies.

| # | Request | What it shows |
|---|---|---|
| 01 | Click "Sign in" | The backend adds PKCE, `state`, `nonce`; the `code_verifier` stays on the server (`JSESSIONID`) |
| 02 | Keycloak's login page | Following the redirect |
| 03 | Type the password | Keycloak sends the code to the backend's callback |
| 04 | Back at the backend | The backend exchanges the code, then sets **its own** cookies (`AUTH_TOKEN`, `REFRESH_TOKEN`) and redirects to the dashboard. Keycloak's tokens never reach the browser |
| 05 | Who am I? | The cookie alone authenticates the API call |
| 06 | "Refresh Now" | New cookies from `REFRESH_TOKEN`, with rotation |
| 07 | Logout | Both cookies expired |
| 08 | Who am I? (after logout) | 401 |
| 09 | Sign in again | Keycloak skips the password: app logout didn't end the SSO session |

### 3 - What Keycloak refuses

Every request here must fail, and the tests check that it fails for the right reason.

| # | Request | Refused because |
|---|---|---|
| 01 | Authorize without PKCE | The client requires PKCE (`Missing parameter: code_challenge_method`) |
| 02 | Unregistered `redirect_uri` | `Invalid parameter: redirect_uri`, with no redirect to the attacker |
| 03-04 | (a real login, to get a code) | |
| 05 | Exchange without `client_secret` | `401 unauthorized_client`; the code survives |
| 06 | Exchange with a wrong `code_verifier` | `PKCE verification failed` |
| 07 | Exchange correctly, after 06 | `Code not valid`: the failed attempt burned the code |

## Notes

- **Variables.** [environments/local.yml](environments/local.yml) holds the URLs, the client and alice's credentials. `clientSecret` is the same value as `KEYCLOAK_CLIENT_SECRET` in [../.env](../.env), local only. Runtime values (`codeVerifier`, `code`, `accessToken`, …) appear in the **Variables** tab as the steps run.
- **Redirects are off** on most requests (request **Settings** tab), so each hop is a request you can read.
- **Scripts run in Bruno's default safe sandbox**, using its built-in `crypto-js` (SHA-256 for PKCE) and `nanoid` (random values). Bruno's `nanoid()` always returns 21 characters, so the 63-character `code_verifier` is three of them joined (PKCE needs 43 to 128).
- **Keycloak's defaults** behind the numbers: access token 5 minutes, code 60 seconds, and *Revoke Refresh Token* off (after a refresh the old refresh token still works).
