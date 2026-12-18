# cartati-team-b — Équipe B — Switch interbancaire

Part of **CARTATI**. Jira component: `Equipe-B` (project key `CFL`).
Shared contracts, starter services and deployment live in
[`cartati-platform`](https://github.com/cartati-ensam/cartati-platform).

```
cartati-team-b/
├── backend/                  Maven build (parent pom + wrapper): the Spring Boot services
│   ├── switch-service/       modules: routing, clearing
│   └── fraud-service/        modules: detection, token
├── stubs/                    WireMock stubs of the issuer, fraud and token APIs
└── .github/workflows/        backend.yml (all services)
```

## Services

| Service | Port | Database | Modules (owner) |
|---|---|---|---|
| `switch-service` | 8084 | `switch_db` | **routing** (P3 Azar): BIN routing, transaction journal, timeout → automatic reversal, idempotency, refunds routed to the issuer, admin fault mode (mode panne). Implements `switch-service.provides-to.acquirer-service.yaml`, calls `fraud-service.provides-to.switch-service.yaml` and `issuer-service.provides-to.switch-service.yaml`.<br>**clearing** (P4 Safia): builds the end-of-day clearing file from the journal and publishes `clearing.file.ready`. |
| `fraud-service` | 8089 | `fraud_db` | **detection** (P4 Safia): fraud rules (frequency, amount, country) → ALLOW / DENY + reason, called by the switch inside its 3 s budget.<br>**token** (P4 Safia, bonus): mobile wallet vault, token → PAN, single-use cryptogram (anti-replay). Its card numbers are encrypted with their own key and never read by detection. |

### Modules inside a service (ADR-0004)

Each service is one Spring Boot app split into modules, one top-level package each, with the
usual layers inside:

```
com.cartati.switching                      com.cartati.fraud
├── SwitchServiceApplication               ├── FraudServiceApplication
├── shared/       (logging)                ├── shared/       (clock)
├── routing/      domain/ dto/ ...         ├── detection/    domain/ dto/ ...
└── clearing/     domain/ dto/ ...         └── token/        domain/ dto/ ...
```

- A module calls another one **only through its `service` package**, never its repositories,
  entities or controllers. `ModuleBoundariesTest` (ArchUnit) fails the build otherwise.
- Inside the app, modules call each other in Java: the clearing batch reads the journal through
  the routing module's services. RabbitMQ is only for talking to **other** services.
- One database per service, each module owns its tables. One Flyway folder per module:
  `db/migration/<first module>` (V1 to V99) and `db/migration/<second module>` (V100 and up).

## Frontend

No frontend. The optional "mode panne" page for the teacher can go in `frontend/` later.

## Run locally

Prerequisites: Java 21, Docker. Maven is not needed: use the wrapper in `backend/`.

switch-service uses `cartati-common`, published to GitHub Packages. CI downloads it with its
token. Locally, either add a GitHub token with `read:packages` to `~/.m2/settings.xml` (server
id `github`), or install it from the platform sources:
`../cartati-platform/mvnw -f ../cartati-platform/libs/cartati-common/pom.xml install -DskipTests`.

```bash
# 1. Shared infra (postgres with one DB per service, rabbitmq, zipkin), from cartati-platform:
docker compose -f ../cartati-platform/deploy/docker-compose.infra.yml --env-file ../cartati-platform/deploy/.env up -d

# 2. Discovery + gateway + user-service (cartati-platform), or run them from the IDE

# 3. Stubs of the other teams (if they are not running)
docker compose -f stubs/docker-compose.stubs.yml up -d

# 4. A service
cd backend
./mvnw -pl switch-service spring-boot:run      # or fraud-service

# All builds and tests (what CI runs; tests start PostgreSQL with Testcontainers)
./mvnw verify
```

Swagger UI: `http://localhost:<port>/swagger-ui.html` · Health: `/actuator/health`

## CI/CD

`.github/workflows/backend.yml`: one job per service (matrix). Build and tests on every PR; on
`main`, CI builds the jar, then the image `ghcr.io/cartati-ensam/<service>:<sha>` (and `latest`).
The Dockerfiles only copy the jar: no Maven and no secret inside Docker.

## Contracts

Clients/servers are generated from `cartati-platform/contracts` at the tag set in
`backend/pom.xml` → `contracts.version`. Moving to a new version is a PR linked to a Jira ticket.

## Conventions

See `cartati-platform/docs/conventions.md` — branches `feature/CFL-42-short-name`,
commits `CFL-42 add automatic reversal`, PR title starts with the Jira key.
