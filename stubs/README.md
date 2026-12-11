# Stubs

WireMock mappings that imitate the **issuer** from the approved contract.

```bash
docker compose -f stubs/docker-compose.stubs.yml up -d
```

Add one mapping per scenario you need: approved, each refusal code, slow response
(`fixedDelayMilliseconds` above the timeout), 503 bank unavailable.
Keep them in sync with the contract version in `pom.xml` (`contracts.version`).
