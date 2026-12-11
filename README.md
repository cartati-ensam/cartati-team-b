# cartati-team-b — Équipe B — Switch interbancaire

Part of **CARTATI**. Jira component: `Equipe-B` (project key `CFL`).
Shared contracts, starter services and deployment live in
[`cartati-platform`](https://github.com/cartati-ensam/cartati-platform).

## Services

| Service | Port | Database | Responsibility |
|---|---|---|---|
| `switch-service` | 8084 | `switch_db` | BIN routing, transaction journal, timeout → automatic reversal, idempotency, refunds routed to the issuer, admin fault mode (mode panne). Implements acquirer-switch, calls fraud, token and switch-issuer. Owner: P3. |
| `clearing-service` | 8085 | `clearing_db` | Builds the end-of-day clearing file from authorized/captured transactions and publishes it to reconciliation. Owner: P4. |
| `token-service` | 8086 | `token_db` | Mobile wallet vault: token → PAN, single-use cryptogram verification (anti-replay). Bonus feature. Owner: P4. |
| `fraud-service` | 8089 | `fraud_db` | Fraud rules (frequency, amount, country) → ALLOW / DENY + reason. Called by the switch inside its 3 s budget. Owner: P4. |

## Frontend

| Folder | What |
|---|---|
| — | No frontend |

## Run locally

Prerequisites: Java 21, Maven 3.9, Docker.

```bash
# 1. Shared infra (postgres with one DB per service, rabbitmq, zipkin, prometheus, grafana)
#    from the cartati-platform repo:
docker compose -f ../cartati-platform/deploy/docker-compose.infra.yml --env-file ../cartati-platform/deploy/.env up -d

# 2. Discovery + gateway + user-service (cartati-platform), or run them from the IDE

# 3. Stubs of the other teams (if they are not running)
docker compose -f stubs/docker-compose.stubs.yml up -d

# 4. A service
mvn -pl services/<service> spring-boot:run
```

Swagger UI: `http://localhost:<port>/swagger-ui.html` · Health: `/actuator/health`

## Contracts

Clients/servers are generated from `cartati-platform/contracts` at the tag set in
`pom.xml` → `contracts.version`. Moving to a new version is a PR linked to a Jira ticket.

## Conventions

See `cartati-platform/docs/conventions.md` — branches `feature/CFL-42-short-name`,
commits `CFL-42 add automatic reversal`, PR title starts with the Jira key.
