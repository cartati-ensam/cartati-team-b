# Stubs

WireMock mappings for Team B's local tests:

- `issuer/` imitates `issuer-service` (port `9002`);
- `fraud/` imitates the detection module of `fraud-service` (port `9003`).
- `token/` imitates the token module of `fraud-service` (port `9004`).

```bash
docker compose -f stubs/docker-compose.stubs.yml up -d
```

The mappings are selected with the test-only `X-Test-Scenario` header. The
default issuer authorization mapping is approved when the header is absent.
Scenarios include each refusal code owned by the issuer, `OTP_REQUIRED`, and a
slow response (`fixedDelayMilliseconds: 3500`, above the switch's 3-second
timeout). The fraud stub has `ALLOW`, `DENY` / `SUSPICION_FRAUDE`, and slow
response scenarios.

`BANQUE_INDISPONIBLE` is deliberately not a 503 mapping. The
`issuer-card-service-down` scenario returns it as a normal `200 REFUSEE` when
the issuer cannot complete its internal live card check; no debit occurred, so
the switch does not reverse. A slow issuer response still causes the switch to
create the same refusal after its 3-second timeout and send the reversal.

The issuer paths follow the v2.1 namespace (`/api/issuer/...`). The public
Team A → Switch contract remains under `/api/switch/...` (CFL-24).

Keep them in sync with the contract version in `pom.xml` (`contracts.version`).

The token stub exposes `POST /api/tokens/resolve`. It resolves a token to a PAN
and issuer, and echoes the request's `transactionId` in the response (WireMock
response templating is enabled in the compose file).

| Scenario (`X-Test-Scenario`) | Status | Behaviour |
|---|---|---|
| *(absent)* | `200` | Default: PAN `4970100000001234`, issuer `ISS01`, after 100 ms |
| `token-replay` | `409` | `application/problem+json`, code `CRYPTOGRAM_REPLAYED` |
| `token-slow` | `200` | Same body as the default, delayed by 700 ms |

The `token-slow` delay (700 ms) stays below the switch's 3-second timeout: it
simulates a slow but successful resolution, not a timeout.
