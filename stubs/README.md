# Stubs

WireMock mappings for Team B's local tests:

- `issuer/` imitates `issuer-auth-service` (port `9002`);
- `fraud/` imitates `fraud-service` (port `9003`).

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
