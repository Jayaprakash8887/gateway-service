# Gateway Service

A Spring Boot Gateway service built with Spring Cloud Gateway for routing and API management.

Main versions:

- Spring Boot 4.2 (Spring Framework 7.1)
- Spring Cloud 2026.0, with Spring Cloud Gateway 5.1 (WebFlux server)
- Jackson 3 for the gateway's own JSON, with Jackson 3's defaults. The gateway passes the bodies it
  routes on as they are. For the JSON it reads and writes itself:
  - The fields of a Java class are written sorted A-Z. The gateway's own answers are maps, so this
    does not change them.
  - A `null` for a number or true/false field is refused. Before, it became 0 or false. For example,
    a Keycloak token answer with `"expires_in": null` now fails the token exchange.
  - Extra content after the JSON is refused.
- JWT checks use Spring Security's JWT library (`spring-security-oauth2-jose`, on Nimbus JOSE + JWT),
  without Spring Security's web setup: the gateway's own filters decide access. It checks the
  signature against the realm's keys (fetched once from `<issuer>/protocol/openid-connect/certs` and
  kept), the issuer, the audience and the expiry. It replaces the auth0 libraries.
- The gateway has no Jackson 2 at all.
- Netty's native HTTP/3 codec is left out of the build: the gateway does not use HTTP/3.
- Gradle 9 (wrapper 9.9.3), JUnit 6

Gateway settings live under `spring.cloud.gateway.server.webflux.*` (routes, CORS). The old
`spring.cloud.gateway.*` names no longer work since Gateway 5.0.

## Prerequisites

- Java 21
- Gradle 9 (or use the included Gradle wrapper)
- Docker (for containerized deployment)

## Local Development

### Build the Application

```bash
# Build the project
./gradlew build

# Run tests
./gradlew test
```

### Run the Application

```bash
# Run the application locally
./gradlew bootRun
```

The gateway needs PostgreSQL with a filled `api_permissions` table (see [Permissions](#permissions)).
It starts on port 8090:
- Gateway: http://localhost:8090
- Health check: http://localhost:8090/actuator/health

## Docker Deployment

```bash
./gradlew bootJar
docker build -t gateway-service .
docker run -p 8090:8090 \
  -e SPRING_DATASOURCE_URL=jdbc:postgresql://db-host:5432/admin_service \
  -e DATABASE_USERNAME=... -e DATABASE_PASSWORD=... \
  -e JWT_ISSUER=... \
  gateway-service
```

## Configuration

The service is configured via `src/main/resources/application.yml`:

- **Port**: 8090
- **Routes**: none in `application.yml`. Each deployment defines its routes with
  `SPRING_CLOUD_GATEWAY_SERVER_WEBFLUX_ROUTES_*` (for example `/v1/events/**` to the collector), and
  adds the `JwtValidationFilter` to the routes that need a login.
- **Database**: `jdbc:postgresql://${POSTGRES_HOST}:${POSTGRES_PORT}/${POSTGRES_DB}`, user
  `DATABASE_USERNAME`, password `DATABASE_PASSWORD`. `SPRING_DATASOURCE_URL` overrides the URL. The
  gateway does not start without the database.
- **Management endpoints**: health and info.

## Permissions

A route with the `JwtValidationFilter` lets a request through only when one of the caller's roles is
a permission that allows the request's HTTP method and path. The roles are read from the token claim
`JWT_ROLES_CLAIM_PATH`, by default `resource_access.gateway-service.roles`: the caller's client roles
of `gateway-service` (the client named by `KEYCLOAK_ROLES_CLIENT_ID`), which the role sync below keeps
in line with the permissions.

The permissions are rows of the `api_permissions` table:

| Column | Meaning |
| --- | --- |
| `permission_name` | The role name in the token, e.g. `EMITTER_INBOUND_WRITE` |
| `http_method` | e.g. `POST` |
| `uri_pattern` | An Ant-style path pattern, e.g. `/v1/events/**` |

The deploy scripts create and fill the table (`k8s/seeds/api_permissions.sql` in deploy-scripts). The
gateway only reads it:

- **At startup, and then every `PERMISSIONS_REFRESH_INTERVAL`** (default `5m`), it loads every row.
  So a row added or changed with SQL takes effect within that time, without a restart.
- If a read fails or finds no rows, the gateway keeps the permissions it already has. At startup
  that is none: the gateway still starts, refuses every request that needs a permission (403), and
  logs a warning until rows are added. So a new environment can start the gateway first and add the
  permissions later.

To add a permission:

```sql
INSERT INTO api_permissions (permission_name, http_method, uri_pattern)
VALUES ('EMITTER_INBOUND_WRITE', 'POST', '/v1/openhim-emitter-adaptor/**');
```

`AUTHORIZATION_ENABLED=false` turns the permission check off; the token is still checked, and the
permissions are then not loaded.

### Keycloak roles

A permission only works for a user who has a Keycloak role with the same name: a client role of the
`gateway-service` client. With the role sync on, the gateway keeps these roles the same as the
permission names in `api_permissions`. So a new permission can be given to users right after its row
is added, and a removed one disappears from Keycloak.

- After each refresh, if the permissions changed since the last sync (or the gateway just started),
  it reads the client's roles from Keycloak. Otherwise it does not call Keycloak.
- It creates the roles that are missing, and updates a role's description when it changed. The
  description lists the permission's HTTP methods and paths, e.g. `GET /v1/insights/**`.
- It deletes every client role of `gateway-service` whose name has no rows left in
  `api_permissions`, however the role was created (by the sync, the realm import or by hand).
  Keycloak then removes the role from **every user and group that has it**, and adding the row back
  later creates a new, empty role: the users have to be given it again. Emptying the whole table
  deletes nothing.
- If Keycloak cannot be reached or refuses, it logs the error and tries again on the next refresh.
  The gateway keeps serving.

| Setting | Default | Meaning |
| --- | --- | --- |
| `KEYCLOAK_ROLE_SYNC_ENABLED` | `false` | Turns the role sync on |
| `KEYCLOAK_SERVER_URL` | `http://localhost:8080/auth` | Keycloak's base URL |
| `KEYCLOAK_REALM` | `cce` | The realm of the roles and of the service account |
| `KEYCLOAK_ROLE_SYNC_CLIENT_ID` | `gateway-role-sync` | The client the gateway logs in as |
| `KEYCLOAK_ROLE_SYNC_CLIENT_SECRET` | _(empty)_ | That client's secret. While it is empty, the sync stays off and the gateway logs a warning at startup. |
| `KEYCLOAK_ROLES_CLIENT_ID` | `gateway-service` | The client that holds the roles |

The client the gateway logs in as needs, in the same realm:

- Client authentication on, and **Service accounts roles** on.
- The service account roles `view-clients` and `manage-clients` of the `realm-management` client.

## Authentication

Protected routes (those with the `JwtValidationFilter`) accept two kinds of credentials:

- **Bearer JWT** — `Authorization: Bearer <token>`. The token is verified against the Keycloak
  realm (`jwt.issuer`), and its roles are matched against the route's required permissions.
- **HTTP Basic** (optional, off by default) — `Authorization: Basic <base64(user:password)>`. When
  enabled, the gateway exchanges the credentials for a Keycloak access token via the OAuth2
  resource-owner-password grant, then runs the same JWT validation/authorization pipeline. Tokens
  are cached per credential until shortly before expiry to avoid a Keycloak round-trip on every
  request. This lets clients that can only send Basic auth (e.g. OpenHIM channels) reach
  JWT-protected routes.

  **Keycloak setup.** Create a **dedicated** client for this flow — do not reuse the
  `gateway-service` client. Configure it as:

  - Client ID: `openhim-basic`
  - Access type: **confidential** (generates a client secret)
  - **Direct Access Grants: enabled** (this is what the password grant requires)
  - Standard Flow: disabled, Service Accounts: disabled

  Then create the OpenHIM service user in the realm and assign it the `EMITTER_INBOUND_WRITE`
  client role. The resource-owner-password grant validates the user's credentials; the dedicated
  client + secret authenticate the gateway itself. Keeping this capability isolated to
  `openhim-basic` means the bearer-only `gateway-service` client keeps its tighter posture.

  Enable it with these environment variables:

  | Variable | Default | Notes |
  | --- | --- | --- |
  | `BASIC_AUTH_ENABLED` | `false` | Set `true` to accept Basic auth |
  | `BASIC_AUTH_TOKEN_URI` | `https://keycloak.mdtlabs.org/realms/smartcare/protocol/openid-connect/token` | Must target the same realm as `JWT_ISSUER` |
  | `BASIC_AUTH_CLIENT_ID` | `openhim-basic` | Dedicated confidential client with **Direct Access Grants** enabled |
  | `BASIC_AUTH_CLIENT_SECRET` | _(empty)_ | The `openhim-basic` client secret — inject as a real secret, never commit |

  > **Note:** the resource-owner-password grant is deprecated in OAuth 2.1 and treated as legacy by
  > Keycloak. It is used here only as a compatibility bridge for Basic-only clients; prefer a proper
  > token-issuing flow long-term where possible.

## Health Checks

The application includes health checks accessible at:
- http://localhost:8090/actuator/health
- http://localhost:8090/actuator/info

The `gateway` actuator endpoint is not exposed. It can read and change the routes without a login
(CVE-2025-41243 in Spring Cloud Gateway 4.3.0, fixed from 4.3.1). Do not add `gateway` to
`management.endpoints.web.exposure.include`.

The actuator has no login of its own. Keep `/actuator` reachable only from inside the cluster. Do not
route it at the ingress.
