# OAuth2 + PKCE self-hosted (Keycloak + Spring Boot)

[English](README.md) | **Português (Brasil)**

Um fluxo de login completo, funcionando, que roda inteiro na sua máquina, para aprender OAuth 2.0 e OpenID Connect mexendo nele:

- **keycloak**: o provedor de identidade. É ele quem guarda os usuários e as senhas.
- **backend/** (Spring Boot): um *cliente confidencial*. Faz o fluxo Authorization Code + PKCE com o Keycloak e depois emite os próprios tokens em cookies HttpOnly.
- **frontend/** (HTML + JS estático no nginx): uma página de login e um dashboard que chama o backend.

Os três sobem com um único `docker compose up`, em HTTPS, com nomes de domínio realistas. Nada depende de serviço externo.

## Sumário

1. [Como rodar](#1-como-rodar)
2. [Confie na CA local](#2-confie-na-ca-local)
3. [O que roda onde](#3-o-que-roda-onde)
4. [O login, passo a passo](#4-o-login-passo-a-passo)
5. [Mantendo a sessão viva](#5-mantendo-a-sessão-viva)
6. [Coisas para experimentar](#6-coisas-para-experimentar)
7. [Onde olhar no código](#7-onde-olhar-no-código)
8. [Solução de problemas](#8-solução-de-problemas)

## 1. Como rodar

Você precisa de Docker (ou Podman 5+) e OpenSSL. No Windows, rode os comandos no Git Bash, que já vem com bash e OpenSSL.

**1. Aponte os três nomes locais para a sua máquina.** Adicione esta linha ao arquivo hosts:

```
127.0.0.1 local.frontend.brunorozendo.dev local.backend.brunorozendo.dev local.auth.brunorozendo.dev
```

- Linux / macOS: `/etc/hosts` (edite com `sudo`)
- Windows: `C:\Windows\System32\drivers\etc\hosts` (edite como Administrador)

Para conferir: `ping local.auth.brunorozendo.dev` tem que responder de `127.0.0.1`.

**2. Gere os certificados.**

```bash
./certs/generate.sh
```

O script segue os passos de [brunorozendo/self-signed-certificate](https://github.com/brunorozendo/self-signed-certificate): primeiro cria a sua própria autoridade certificadora (`certs/ca/ca.crt`), depois um certificado para o frontend, um para o backend e um para o Keycloak, todos assinados por essa CA. As chaves são ECDSA P-384: em dezembro de 2026 a Mozilla começou a abandonar a P-256 como medida provisória da transição pós-quântica ([anúncio](https://blog.mozilla.org/en/mozilla/post-quantum-transition/)). Não Ed25519, que os navegadores recusam em certificados de servidor. Rodar de novo mantém a sua CA e renova só os três certificados.

**3. Confie na CA local**, uma vez por máquina: veja a [seção 2](#2-confie-na-ca-local). Só a CA precisa ser instalada, porque os três certificados ganham confiança através dela.

**4. Suba tudo.**

```bash
docker compose up --build        # ou: podman compose up --build
```

O primeiro build baixa o Gradle e as dependências Java, então leva alguns minutos. Está pronto quando o log mostrar `Started OAuth2Application`.

**5. Faça login.** Abra https://local.frontend.brunorozendo.dev:8631, clique em **Sign in with Keycloak** e use um dos usuários de demonstração:

| Usuário | Senha | Observação |
|---|---|---|
| `alice` | `alice` | e-mail verificado |
| `bob` | `bob` | e-mail não verificado (repare no `emailVerified` no dashboard) |

O console de administração do Keycloak fica em https://local.auth.brunorozendo.dev:8443/admin (usuário `admin`, senha `admin`). Veja o realm **oauth2-example** e o client **oauth2-example**.

O Keycloak guarda os dados dentro do container e recria o realm a partir de [keycloak/realm-oauth2-example.json](keycloak/realm-oauth2-example.json) sempre que o container é recriado. O que você mudar no console se perde nessa hora, o que é bom para experimentar.

O client secret fica no [.env](.env), que o compose lê sozinho. Ele está no git de propósito: só protege o Keycloak que roda na sua máquina. Um deploy de verdade mantém segredos fora do git.

## 2. Confie na CA local

Escolha o seu sistema e depois reinicie o navegador.

| Sistema | Comando |
|---|---|
| Fedora / RHEL | `sudo cp certs/ca/ca.crt /etc/pki/ca-trust/source/anchors/oauth2-example-local-ca.pem && sudo update-ca-trust` |
| Debian / Ubuntu | `sudo cp certs/ca/ca.crt /usr/local/share/ca-certificates/oauth2-example-local-ca.crt && sudo update-ca-certificates` |
| macOS | `sudo security add-trusted-cert -d -r trustRoot -k /Library/Keychains/System.keychain certs/ca/ca.crt` |
| Windows (PowerShell como Administrador) | `certutil -addstore -f Root certs\ca\ca.crt` |

Alguns navegadores têm a própria lista:

- **Firefox** (menos no Fedora, onde ele lê a lista do sistema): Configurações → Privacidade e Segurança → Certificados → Ver certificados → Autoridades → Importar `certs/ca/ca.crt`, e marque "Confiar nesta CA para identificar sites".
- **Chrome / Chromium no Linux**, se ainda avisar: `certutil -d sql:$HOME/.pki/nssdb -A -t "C,," -n oauth2-example-local-ca -i certs/ca/ca.crt` (pacote `nss-tools` ou `libnss3-tools`).

> **Guarde `certs/ca/ca.pkcs8` em segredo.** Depois que a sua máquina confia nessa CA, quem tiver a chave dela consegue criar certificados que o seu navegador aceita. A CA tem *restrição de nomes* (`nameConstraints` em [certs/ca/certificate_signing_request.cnf](certs/ca/certificate_signing_request.cnf)): ela só vale para `*.brunorozendo.dev` e `localhost`, então uma chave roubada não consegue se passar pelo seu banco (o Chromium responde `NET::ERR_CERT_INVALID`). Ela ainda consegue se passar por esses nomes, por isso cada desenvolvedor gera a própria CA, e o `.gitignore` mantém todas as chaves e certificados fora do git. CAs criadas antes dessa mudança não têm a restrição: apague `certs/ca/ca.*`, rode `./certs/generate.sh` e confie no `ca.crt` novo. Para desfazer, apague o arquivo que você copiou e rode de novo `update-ca-trust` / `update-ca-certificates` (macOS: remova "OAuth2 Example Local CA" no Acesso às Chaves; Windows: `certutil -delstore Root "OAuth2 Example Local CA"`).

## 3. O que roda onde

![O que roda onde](diagrams/01-architecture.svg)

| Serviço | URL | Container | Configurado em |
|---|---|---|---|
| Frontend | https://local.frontend.brunorozendo.dev:8631 | `oauth2-frontend` | [frontend/nginx.conf](frontend/nginx.conf), [frontend/src/js/config.js](frontend/src/js/config.js) |
| Backend | https://local.backend.brunorozendo.dev:9103 | `oauth2-backend` | [backend/src/main/resources/application.yml](backend/src/main/resources/application.yml) |
| Keycloak | https://local.auth.brunorozendo.dev:8443 | `oauth2-keycloak` | [keycloak/realm-oauth2-example.json](keycloak/realm-oauth2-example.json), [docker-compose.yml](docker-compose.yml) |

Por que esses nomes e não `localhost`:

- **O Keycloak só redireciona para URLs cadastradas.** O client lista o callback do backend exatamente: esquema, host, porta e caminho.
- **Cookies.** Frontend e backend têm o mesmo domínio pai, `brunorozendo.dev`, então o navegador os trata como o mesmo *site* e envia os cookies `SameSite=Lax` do backend nas chamadas de API do dashboard. Os cookies também são `Secure` (só HTTPS), por isso tudo roda em HTTPS.
- **Uma única URL para o Keycloak, em todo lugar.** O Keycloak escreve a própria URL em todo token como emissor (`iss`), e o backend recusa tokens de qualquer outro emissor. Então o navegador *e* o backend precisam chamar o Keycloak como `https://local.auth.brunorozendo.dev:8443`. O container do backend chega até ele passando pela sua máquina, graças ao `extra_hosts: host-gateway` no [docker-compose.yml](docker-compose.yml).
- **O backend também é um cliente HTTPS.** Ele chama o endpoint de token do Keycloak, então o Java também precisa confiar na CA local. Não basta o seu navegador confiar. O [backend/docker-entrypoint.sh](backend/docker-entrypoint.sh) adiciona a CA ao trust store do Java quando o container sobe.

## 4. O login, passo a passo

![Login com Authorization Code + PKCE](diagrams/02-login-flow.svg)

Repare que:

- **Só o Keycloak vê a senha.** O backend nunca encosta nela. Em vez disso, recebe uma prova do login: um `code` de uso único.
- **O code sozinho não vale nada.** Para trocá-lo por tokens (passo 10), o backend também precisa enviar o `client_secret` e o `code_verifier`. O Keycloak confere se `SHA-256(code_verifier)` bate com o `code_challenge` que recebeu no passo 5. Isso é o PKCE: quem roubar o code do redirecionamento não consegue usá-lo.
- **O `state`** amarra o callback ao login que este navegador começou, o que impede cross-site request forgery. **O `nonce`** amarra o ID token a este login.
- **Os tokens do Keycloak ficam no servidor.** Depois de verificar o ID token, o backend emite os *próprios* tokens em cookies (passo 14). Dali em diante o frontend só conversa com o backend.
- **O Spring Security faz os passos 3 a 13 por você**, a partir das poucas linhas de configuração do `oauth2Login()` (veja a [seção 7](#7-onde-olhar-no-código)).

Veja acontecer:

- **No navegador:** DevTools → Network, marque "Preserve log" e faça login. Cada redirecionamento do diagrama aparece ali.
- **No terminal:** `./scripts/login-with-curl.sh` roda o mesmo fluxo com curl e mostra cada requisição: os parâmetros do PKCE, o code, os cookies e o JWT decodificado. `KC_USER=bob KC_PASS=bob ./scripts/login-with-curl.sh` faz login como bob.
- **No Bruno:** [apis/](apis/README.md) é uma collection do [Bruno](https://www.usebruno.com/) com o fluxo inteiro em requisições que você envia uma a uma, cada uma com documentação e testes. Uma pasta faz o papel do cliente OAuth2 direto contra o Keycloak, outra faz login pelo app, e a terceira prova o que o Keycloak recusa. No app, abra a pasta `apis/`, escolha o ambiente **local** e aponte **Preferences → General → Use Custom CA Certificate** para `certs/ca/ca.crt`. No terminal: `cd apis && npx @usebruno/cli@4.4.0 run --env local --cacert ../certs/ca/ca.crt`.

## 5. Mantendo a sessão viva

![Refresh e logout](diagrams/03-refresh-and-logout.svg)

| Cookie | Guarda | Duração | Enviado para |
|---|---|---|---|
| `AUTH_TOKEN` | access token: quem é você | 1 hora | toda requisição ao backend (`Path=/`) |
| `REFRESH_TOKEN` | refresh token: permissão para pegar um par novo | 30 dias | só `/api/auth/session/...` (`Path=/api/auth/session`) |

O dashboard faz uma contagem regressiva até o access token expirar. Ao chegar em 0, ou quando você clica em **Refresh Now**, ele chama `POST /api/auth/session/refresh` e recebe um par novo de cookies.

Repare que:

- **Os dois cookies são `HttpOnly`**, então um script injetado na página (XSS) não consegue lê-los. O dashboard só fica sabendo do `expiresAt`.
- **O refresh token viaja o mínimo possível.** O `Path` do cookie o mantém fora das chamadas normais de API.
- **Cada refresh troca o refresh token também** (rotação).
- **Cada token diz o que é** (`typ`: `access` ou `refresh`), então a API recusa um refresh token e o endpoint de refresh recusa um access token.
- **O login usa uma sessão HTTP (`JSESSIONID`) só durante os redirecionamentos**, para lembrar state, nonce e code_verifier. Depois disso, os cookies são a única coisa que identifica você. O [SecurityConfig](backend/src/main/java/com/brunorozendo/oauth2/config/SecurityConfig.java) impede o Spring de guardar o usuário logado nessa sessão também; senão, o `JSESSIONID` sozinho manteria você logado depois do logout.

Limites deste exemplo, bons para discutir:

- **O logout não revoga tokens.** Os tokens são JWTs sem estado, e o servidor não guarda lista deles. O logout apaga os cookies do navegador, mas um refresh token copiado continua válido até expirar, e o anterior também, depois de uma rotação. Sistemas reais guardam um id do token (`jti`) para revogar tokens e detectar um que foi reutilizado.
- **Sair do app não tira você do Keycloak.** O Keycloak mantém a própria sessão (os próprios cookies em `local.auth…`), então o próximo **Sign in** volta direto, sem pedir senha. É o single sign-on funcionando como deveria. Um logout completo também manda o navegador para o `end_session_endpoint` do Keycloak.

## 6. Coisas para experimentar

- **Adultere o code:** no `./scripts/login-with-curl.sh`, troque um caractere do `code=` em `$CALLBACK` antes do passo 4 segui-lo. O Keycloak não resgata um code que não emitiu, então o backend manda você para `/?error=auth_failed`.
- **Dê um client secret errado ao backend:** `KEYCLOAK_CLIENT_SECRET=wrong docker compose up -d --force-recreate backend` e faça login. O Keycloak aceita a senha e emite um code, mas a troca por tokens (passo 10) falha: `/?error=auth_failed`. Rode o mesmo comando sem a variável para voltar ao normal.
- **Remova uma redirect URI** no console de administração (Clients → oauth2-example → Valid redirect URIs) e faça login: o Keycloak recusa com "Invalid parameter: redirect_uri".
- **Encurte o access token** para 30 segundos (`app.jwt.expiration-seconds` no `application.yml`, depois rebuild) e veja o dashboard renovar sozinho.
- **Decodifique um cookie, localmente:** copie o `AUTH_TOKEN` em DevTools → Application → Cookies e rode `jq -R 'split(".")[1] | gsub("-";"+") | gsub("_";"/") | @base64d | fromjson' <<< "$TOKEN"`. Qualquer um lê o conteúdo: ele é assinado, não criptografado. Não cole token vivo em site nenhum, e tire os cookies de um arquivo HAR antes de compartilhar: em 2023, tokens de sessão dentro de HARs enviados ao suporte da Okta foram usados para sequestrar sessões de clientes ([relatório da Okta](https://sec.okta.com/articles/2023/11/unauthorized-access-oktas-support-case-management-system-root-cause/)).
- **Ligue os logs do Spring Security:** coloque `org.springframework.security: DEBUG` no `application.yml` e acompanhe cada passo do login em `docker compose logs -f backend`.

## 7. Onde olhar no código

| Arquivo | O que faz |
|---|---|
| [application.yml](backend/src/main/resources/application.yml) | O cadastro do client do Keycloak: client id e secret, scopes, redirect URI, emissor. O Spring descobre todos os endpoints do Keycloak a partir do emissor. |
| [SecurityConfig.java](backend/src/main/java/com/brunorozendo/oauth2/config/SecurityConfig.java) | `oauth2Login()` (o fluxo inteiro), quais endpoints exigem token, CORS, o contexto de segurança por requisição |
| [OAuth2SuccessHandlerConfig.java](backend/src/main/java/com/brunorozendo/oauth2/config/OAuth2SuccessHandlerConfig.java) | Depois de um login bem-sucedido: lê os dados do usuário, grava os dois cookies, redireciona para o dashboard |
| [JwtConfig.java](backend/src/main/java/com/brunorozendo/oauth2/config/JwtConfig.java) | Cria e verifica os JWTs do app, monta os cookies |
| [JwtAuthFilterConfig.java](backend/src/main/java/com/brunorozendo/oauth2/config/JwtAuthFilterConfig.java) | Em toda requisição: um access token válido no `AUTH_TOKEN` significa que você está logado |
| [OAuth2Controller.java](backend/src/main/java/com/brunorozendo/oauth2/controller/OAuth2Controller.java) | `GET /api/auth/user`, `POST /api/auth/session/refresh`, `POST /api/auth/logout` |
| [auth.js](frontend/src/js/auth.js), [dashboard.js](frontend/src/js/dashboard.js) | O frontend: inicia o login, mostra o perfil, faz a contagem, renova, sai |
| [realm-oauth2-example.json](keycloak/realm-oauth2-example.json) | O lado do Keycloak: realm, client (PKCE S256 obrigatório, redirect URI exata), usuários de demonstração |

Os diagramas são fontes PlantUML em [diagrams/](diagrams/), com textos em inglês. Depois de editar um, gere de novo com `plantuml -tsvg diagrams/<nome>.puml`.

## 8. Solução de problemas

| Sintoma | Causa e solução |
|---|---|
| `NET::ERR_CERT_AUTHORITY_INVALID` / "Sua conexão não é particular" | A CA ainda não é confiável ([seção 2](#2-confie-na-ca-local)), o navegador não foi reiniciado, ou é Firefox/Chrome no Linux com lista própria. |
| `NET::ERR_CERT_COMMON_NAME_INVALID` | Você abriu um nome que os certificados não cobrem. Use exatamente os três nomes `local.*.brunorozendo.dev`. |
| O backend cai com `Error reading certificate or key from file 'file:/certs/backend.crt'` | Os certificados não foram gerados. Rode `./certs/generate.sh`. |
| O backend cai com `Unable to resolve Configuration with the provided Issuer` … `Connection refused` | O backend não alcança o Keycloak em `local.auth.brunorozendo.dev:8443`. Confira se o Keycloak está de pé (`docker compose ps`) e se o `extra_hosts` continua no `docker-compose.yml`. |
| O dashboard mostra "Error loading profile" | O navegador não consegue chamar o backend: em geral o certificado do backend não é confiável neste navegador. Abra https://local.backend.brunorozendo.dev:9103/actuator/health uma vez; tem que carregar sem aviso. |
| O Keycloak diz "Invalid parameter: redirect_uri" | A redirect URI que o backend enviou não está cadastrada no client. Abra o app pelo nome e porta exatos, não por `localhost`. |
| De volta à página de login com "Your session has expired" | Normal depois de 30 dias ou depois do logout. Faça login de novo. |
| De volta à página de login com "Could not renew your session" | O refresh falhou sem um 401: o backend está fora do ar ou o certificado dele não é confiável. Confira a URL de health acima. |
| `required variable KEYCLOAK_CLIENT_SECRET is missing a value` | O `.env` sumiu ou foi esvaziado. Restaure pelo git. |
| Uma mudança no código não aparece (Podman) | `podman compose up --build` reconstrói a imagem mas mantém o container antigo. Adicione `--force-recreate`. O Docker Compose recria sozinho. |
