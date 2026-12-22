# Self-hosted OAuth2 + PKCE (Keycloak + Spring Boot)

**English** | [Português (Brasil)](README_pt_br.md)

A complete, working login flow that runs entirely on your machine, to learn OAuth 2.0 and OpenID Connect by poking at it:

- **keycloak**: the identity provider. It owns the users and their passwords.
- **backend/** (Spring Boot): a *confidential client*. It runs the Authorization Code + PKCE flow with Keycloak, then issues its own tokens as HttpOnly cookies.
- **frontend/** (static HTML + JS on nginx): a login page, and a dashboard that calls the backend.

All three run with one `docker compose up`, over HTTPS, on real-looking names. Nothing depends on an outside service.

## Contents

1. [Run it](#1-run-it)
2. [Trust the local CA](#2-trust-the-local-ca)
3. [What runs where](#3-what-runs-where)
4. [The login, step by step](#4-the-login-step-by-step)
5. [Keeping the session alive](#5-keeping-the-session-alive)
6. [Things to try](#6-things-to-try)
7. [Where to look in the code](#7-where-to-look-in-the-code)
8. [Troubleshooting](#8-troubleshooting)

## 1. Run it

You need Docker (or Podman 5+) and OpenSSL. On Windows, run the commands in Git Bash, which ships with both bash and OpenSSL.

**1. Point the three local names at your machine.** Add this line to your hosts file:

```
127.0.0.1 local.frontend.brunorozendo.dev local.backend.brunorozendo.dev local.auth.brunorozendo.dev
```

- Linux / macOS: `/etc/hosts` (edit with `sudo`)
- Windows: `C:\Windows\System32\drivers\etc\hosts` (edit as Administrator)

Check it: `ping local.auth.brunorozendo.dev` must answer from `127.0.0.1`.

**2. Create the certificates.**

```bash
./certs/generate.sh
```

It follows the steps from [brunorozendo/self-signed-certificate](https://github.com/brunorozendo/self-signed-certificate): first your own certificate authority (`certs/ca/ca.crt`), then one certificate each for the frontend, the backend and Keycloak, all signed by that CA. Keys are ECDSA P-384: in December 2026 Mozilla started moving away from P-256 as an interim post-quantum measure ([announcement](https://blog.mozilla.org/en/mozilla/post-quantum-transition/)). Not Ed25519, which browsers refuse for server certificates. Running it again keeps your CA and renews the three certificates.

**3. Trust the local CA**, once per machine: see [section 2](#2-trust-the-local-ca). Only the CA needs installing, because the three certificates are trusted through it.

**4. Start everything.**

```bash
docker compose up --build        # or: podman compose up --build
```

The first build downloads Gradle and the Java dependencies, so it takes a few minutes. It's ready when the log shows `Started OAuth2Application`.

**5. Log in.** Open https://local.frontend.brunorozendo.dev:8631, click **Sign in with Keycloak**, and use one of the demo users:

| User | Password | Note |
|---|---|---|
| `alice` | `alice` | email verified |
| `bob` | `bob` | email not verified (look at `emailVerified` on the dashboard) |

The Keycloak admin console is at https://local.auth.brunorozendo.dev:8443/admin (user `admin`, password `admin`). Look at realm **oauth2-example**, client **oauth2-example**.

Keycloak keeps its data inside the container and rebuilds the realm from [keycloak/realm-oauth2-example.json](keycloak/realm-oauth2-example.json) whenever the container is recreated. Changes you make in the console are lost then, which is handy for experiments.

The client secret is in [.env](.env), which compose reads on its own. It's committed on purpose: it only protects the Keycloak on your machine. A real deployment keeps secrets out of git.

## 2. Trust the local CA

Pick your system, then restart the browser.

| System | Command |
|---|---|
| Fedora / RHEL | `sudo cp certs/ca/ca.crt /etc/pki/ca-trust/source/anchors/oauth2-example-local-ca.pem && sudo update-ca-trust` |
| Debian / Ubuntu | `sudo cp certs/ca/ca.crt /usr/local/share/ca-certificates/oauth2-example-local-ca.crt && sudo update-ca-certificates` |
| macOS | `sudo security add-trusted-cert -d -r trustRoot -k /Library/Keychains/System.keychain certs/ca/ca.crt` |
| Windows (PowerShell as Administrator) | `certutil -addstore -f Root certs\ca\ca.crt` |

Some browsers keep their own list:

- **Firefox** (except on Fedora, where it reads the system list): Settings → Privacy & Security → Certificates → View Certificates → Authorities → Import `certs/ca/ca.crt`, and tick "Trust this CA to identify websites".
- **Chrome / Chromium on Linux**, if it still warns: `certutil -d sql:$HOME/.pki/nssdb -A -t "C,," -n oauth2-example-local-ca -i certs/ca/ca.crt` (package `nss-tools` or `libnss3-tools`).

> **Keep `certs/ca/ca.pkcs8` private.** Once your machine trusts this CA, anyone holding its key can make certificates your browser accepts. The CA is *name-constrained* (`nameConstraints` in [certs/ca/certificate_signing_request.cnf](certs/ca/certificate_signing_request.cnf)): it can only vouch for `*.brunorozendo.dev` and `localhost`, so a stolen key can't impersonate your bank (Chromium answers `NET::ERR_CERT_INVALID`). It can still impersonate those names, so every developer generates their own CA, and `.gitignore` keeps all keys and certificates out of git. CAs created before this change have no constraint: delete `certs/ca/ca.*`, run `./certs/generate.sh` and trust the new `ca.crt`. To undo the trust, delete the file you copied and re-run `update-ca-trust` / `update-ca-certificates` (macOS: remove "OAuth2 Example Local CA" in Keychain Access; Windows: `certutil -delstore Root "OAuth2 Example Local CA"`).

## 3. What runs where

![What runs where](diagrams/01-architecture.svg)

| Service | URL | Container | Configured in |
|---|---|---|---|
| Frontend | https://local.frontend.brunorozendo.dev:8631 | `oauth2-frontend` | [frontend/nginx.conf](frontend/nginx.conf), [frontend/src/js/config.js](frontend/src/js/config.js) |
| Backend | https://local.backend.brunorozendo.dev:9103 | `oauth2-backend` | [backend/src/main/resources/application.yml](backend/src/main/resources/application.yml) |
| Keycloak | https://local.auth.brunorozendo.dev:8443 | `oauth2-keycloak` | [keycloak/realm-oauth2-example.json](keycloak/realm-oauth2-example.json), [docker-compose.yml](docker-compose.yml) |

Why these names and not `localhost`:

- **Keycloak redirects only to registered URLs.** The client lists the backend's callback exactly, including scheme, host, port and path.
- **Cookies.** Frontend and backend share the parent domain `brunorozendo.dev`, so the browser treats them as the same *site* and sends the backend's `SameSite=Lax` cookies on the dashboard's API calls. The cookies are also `Secure` (HTTPS only), so everything runs on HTTPS.
- **One URL for Keycloak, everywhere.** Keycloak writes its URL into every token as the issuer (`iss`), and the backend rejects tokens from any other issuer. So the browser *and* the backend must call Keycloak as `https://local.auth.brunorozendo.dev:8443`. The backend container reaches it through your machine, thanks to `extra_hosts: host-gateway` in [docker-compose.yml](docker-compose.yml).
- **The backend is an HTTPS client too.** It calls Keycloak's token endpoint, so Java must trust the local CA as well. Your browser trusting it isn't enough. [backend/docker-entrypoint.sh](backend/docker-entrypoint.sh) adds the CA to Java's trust store when the container starts.

## 4. The login, step by step

![Login with Authorization Code + PKCE](diagrams/02-login-flow.svg)

Things to notice:

- **Only Keycloak sees the password.** The backend never handles it. It gets proof of the login instead: a one-time `code`.
- **The code alone is worthless.** To trade it for tokens (step 10), the backend must also send the `client_secret` and the `code_verifier`. Keycloak checks that `SHA-256(code_verifier)` matches the `code_challenge` it received in step 5. That is PKCE: someone who steals the code from the redirect can't use it.
- **`state`** ties the callback to the login this browser started, which stops cross-site request forgery. **`nonce`** ties the ID token to this login.
- **Keycloak's tokens stay on the server.** After verifying the ID token, the backend issues *its own* tokens as cookies (step 14). From then on the frontend only talks to the backend.
- **Spring Security does steps 3 to 13 for you**, from the few lines of `oauth2Login()` config (see [section 7](#7-where-to-look-in-the-code)).

Watch it yourself:

- **In the browser:** DevTools → Network, tick "Preserve log", then sign in. Every redirect above shows up.
- **In the terminal:** `./scripts/login-with-curl.sh` runs the same flow with curl and prints each request: the PKCE parameters, the code, the cookies, and the decoded JWT. `KC_USER=bob KC_PASS=bob ./scripts/login-with-curl.sh` signs in as bob.
- **In Bruno:** [apis/](apis/README.md) is a [Bruno](https://www.usebruno.com/) collection with the whole flow as requests you can send one by one, each with its docs and tests. One folder plays the OAuth2 client against Keycloak directly, one logs in through the app, and one proves what Keycloak refuses. From the terminal: `cd apis && npx @usebruno/cli@4.4.0 run --env local --cacert ../certs/ca/ca.crt`.

## 5. Keeping the session alive

![Refresh and logout](diagrams/03-refresh-and-logout.svg)

| Cookie | Holds | Lifetime | Sent to |
|---|---|---|---|
| `AUTH_TOKEN` | access token: who you are | 1 hour | every request to the backend (`Path=/`) |
| `REFRESH_TOKEN` | refresh token: permission to get a new pair | 30 days | only `/api/auth/session/...` (`Path=/api/auth/session`) |

The dashboard counts down to the access token's expiry. At 0, or when you click **Refresh Now**, it calls `POST /api/auth/session/refresh` and gets a new pair of cookies.

Things to notice:

- **Both cookies are `HttpOnly`**, so a script injected into the page (XSS) can't read them. The dashboard only ever learns `expiresAt`.
- **The refresh token travels as little as possible.** Its cookie `Path` keeps it out of normal API calls.
- **Every refresh replaces the refresh token too** (rotation).
- **Each token says what it is** (`typ`: `access` or `refresh`), so the API rejects a refresh token and the refresh endpoint rejects an access token.
- **The login uses an HTTP session (`JSESSIONID`) only during the redirects**, to remember state, nonce and code_verifier. After that, the cookies are the only thing that identifies you. [SecurityConfig](backend/src/main/java/com/brunorozendo/oauth2/config/SecurityConfig.java) keeps Spring from also storing the logged-in user in that session, or the `JSESSIONID` alone would keep you logged in after logout.

Limits of this example, worth discussing:

- **Logout doesn't revoke tokens.** The tokens are stateless JWTs, and the server keeps no list of them. Logout deletes the cookies from the browser, but a copied refresh token stays valid until it expires, and so does the previous one after a rotation. Real systems store a token id (`jti`) to revoke tokens and to spot a reused one.
- **Logging out of the app doesn't log you out of Keycloak.** Keycloak keeps its own session (its own cookies on `local.auth…`), so the next **Sign in** comes straight back without asking for a password. That is single sign-on working as designed. A full logout also sends the browser to Keycloak's `end_session_endpoint`.

## 6. Things to try

- **Tamper with the code:** in `./scripts/login-with-curl.sh`, change one character of `$CALLBACK`'s `code=` before step 4 follows it. Keycloak won't redeem a code it didn't issue, so the backend sends you to `/?error=auth_failed`.
- **Give the backend a wrong client secret:** `KEYCLOAK_CLIENT_SECRET=wrong docker compose up -d --force-recreate backend`, then sign in. Keycloak accepts the password and issues a code, but the token exchange (step 10) fails: `/?error=auth_failed`. Run the same command without the variable to go back.
- **Remove a redirect URI** in the admin console (Clients → oauth2-example → Valid redirect URIs) and sign in: Keycloak refuses with "Invalid parameter: redirect_uri".
- **Shorten the access token** to 30 seconds (`app.jwt.expiration-seconds` in `application.yml`, then rebuild) and watch the dashboard refresh on its own.
- **Decode a cookie, locally:** copy `AUTH_TOKEN` from DevTools → Application → Cookies and run `jq -R 'split(".")[1] | gsub("-";"+") | gsub("_";"/") | @base64d | fromjson' <<< "$TOKEN"`. The payload is readable by anyone: signed, not encrypted. Don't paste live tokens into websites, and strip cookies from a HAR file before you share it: in 2023, session tokens inside HAR files uploaded to Okta's support system were used to hijack customer sessions ([Okta's root-cause report](https://sec.okta.com/articles/2023/11/unauthorized-access-oktas-support-case-management-system-root-cause/)).
- **Turn on Spring Security's logs:** set `org.springframework.security: DEBUG` in `application.yml` and follow every step of the login in `docker compose logs -f backend`.

## 7. Where to look in the code

| File | What it does |
|---|---|
| [application.yml](backend/src/main/resources/application.yml) | The Keycloak client registration: client id and secret, scopes, redirect URI, issuer. Spring finds every Keycloak endpoint from the issuer. |
| [SecurityConfig.java](backend/src/main/java/com/brunorozendo/oauth2/config/SecurityConfig.java) | `oauth2Login()` (the whole flow), which endpoints need a token, CORS, the per-request security context |
| [OAuth2SuccessHandlerConfig.java](backend/src/main/java/com/brunorozendo/oauth2/config/OAuth2SuccessHandlerConfig.java) | After a successful login: read the user's claims, set the two cookies, redirect to the dashboard |
| [JwtConfig.java](backend/src/main/java/com/brunorozendo/oauth2/config/JwtConfig.java) | Mints and verifies the app's JWTs, builds the cookies |
| [JwtAuthFilterConfig.java](backend/src/main/java/com/brunorozendo/oauth2/config/JwtAuthFilterConfig.java) | On every request: a valid access token in `AUTH_TOKEN` means you're logged in |
| [OAuth2Controller.java](backend/src/main/java/com/brunorozendo/oauth2/controller/OAuth2Controller.java) | `GET /api/auth/user`, `POST /api/auth/session/refresh`, `POST /api/auth/logout` |
| [auth.js](frontend/src/js/auth.js), [dashboard.js](frontend/src/js/dashboard.js) | The frontend: start the login, show the profile, count down, refresh, logout |
| [realm-oauth2-example.json](keycloak/realm-oauth2-example.json) | The Keycloak side: realm, client (PKCE S256 required, exact redirect URI), demo users |

The diagrams are PlantUML sources in [diagrams/](diagrams/). After editing one, re-render it with `plantuml -tsvg diagrams/<name>.puml`.

## 8. Troubleshooting

| Symptom | Cause and fix |
|---|---|
| `NET::ERR_CERT_AUTHORITY_INVALID` / "Your connection is not private" | The CA isn't trusted yet ([section 2](#2-trust-the-local-ca)), the browser wasn't restarted, or it's Firefox/Chrome on Linux with its own list. |
| `NET::ERR_CERT_COMMON_NAME_INVALID` | You opened a name the certificates don't cover. Use exactly the three `local.*.brunorozendo.dev` names. |
| Backend exits with `Error reading certificate or key from file 'file:/certs/backend.crt'` | The certificates weren't generated. Run `./certs/generate.sh`. |
| Backend exits with `Unable to resolve Configuration with the provided Issuer` … `Connection refused` | The backend can't reach Keycloak at `local.auth.brunorozendo.dev:8443`. Check that Keycloak is up (`docker compose ps`), and that `extra_hosts` is still in `docker-compose.yml`. |
| Dashboard shows "Error loading profile" | The browser can't call the backend: usually the backend's certificate isn't trusted in this browser. Open https://local.backend.brunorozendo.dev:9103/actuator/health once; it must load with no warning. |
| Keycloak says "Invalid parameter: redirect_uri" | The redirect URI the backend sent isn't registered on the client. Open the app by its exact name and port, not `localhost`. |
| Back on the login page with "Your session has expired" | Normal after 30 days or after logout. Sign in again. |
| Back on the login page with "Could not renew your session" | The refresh request failed without a 401: the backend is down, or its certificate isn't trusted. Check the health URL above. |
| `required variable KEYCLOAK_CLIENT_SECRET is missing a value` | `.env` is missing or was emptied. Restore it from git. |
| A code change doesn't show up (Podman) | `podman compose up --build` rebuilds the image but keeps the old container. Add `--force-recreate`. Docker Compose recreates on its own. |
