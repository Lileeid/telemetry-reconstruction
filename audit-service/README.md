# audit-service

Role: subscribes to every business topic and persists the observed event chain as **ground
truth** — the reference graph the Correlation Engine is scored against. Publishes nothing.

Port: 8085

## Consumes

All 6 business topics: `orders.created`, `payments.completed`, `payments.failed`,
`stock.reserved`, `stock.failed`, `notifications.sent`.

Each consumed record is persisted with the full business metadata envelope (parsed from the JSON
payload — `eventId`, `eventType`, `eventVersion`, `transactionId`, `correlationId`,
`causationId`, `sourceService`, `occurredAt`), plus `topic`, `kafkaKey`, `partition`,
`kafkaOffset`, the full `payload` (TEXT), and serialized Kafka headers, for deduplication
(`topic + partition + offset` unique constraint) and research reconstruction.

`causationId` is ground truth metadata used to build the reference causal graph — the Correlation
Engine must never read it.

## Query API

- `GET /api/audit/events/by-transaction/{transactionId}`
- `GET /api/audit/events/by-correlation/{correlationId}`
- `GET /api/audit/events/{eventId}`

## Schema

Uses Flyway migrations with `ddl-auto: validate` (the other persistence services currently run
`ddl-auto: update` — see the repo's `CLAUDE.md` for this known drift).

## Run standalone

```bash
./mvnw spring-boot:run
```

Requires Kafka and PostgreSQL (see repo root `docker compose up`).
