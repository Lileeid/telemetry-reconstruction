# Business Transaction Reconstruction in Event-Driven Microservices

Experimental research testbed for studying business transaction reconstruction in event-driven microservices using OpenTelemetry traces, Kafka messages, and application logs. The system implements an order-processing saga with an audit trail used as ground truth for future algorithm evaluation.

## Research problem

In event-driven microservices, a single business transaction is split across asynchronous Kafka messages and multiple services. Reconstructing the full causal chain from runtime telemetry alone is non-trivial because there is no single synchronous call stack.

## Research idea

```
Observed telemetry → reconstructed causal graph → comparison with ground truth (audit-service)
```

See [docs/research.md](docs/research.md) for the method, and [docs/results.md](docs/results.md)
for measured results.

## Architecture

```mermaid
flowchart TB
    Client([Client])

    subgraph HTTP["HTTP layer"]
        GW[api-gateway :8080]
    end

    subgraph Business["Business services"]
        OS[order-service :8081]
        PS[payment-service :8082]
        IS[inventory-service :8083]
        NS[notification-service :8084]
    end

    subgraph GroundTruth["Ground truth"]
        AS[audit-service :8085]
        PG[(PostgreSQL)]
    end

    Client -->|HTTP POST /api/orders| GW
    GW --> OS

    OS -->|orders.created| PS
    PS -->|payments.completed / payments.failed| IS
    IS -->|stock.reserved / stock.failed| NS

    OS & PS & IS & NS -->|all business topics| AS
    AS --> PG
    OS & PS & IS & NS --> PG
```

Each service owns its own Postgres schema (`order_service`, `payment_service`,
`inventory_service`, `notification_service`, `audit_service` — the last on Flyway migrations,
the rest on `ddl-auto: update`).

Per-service detail (port, events published/consumed with field tables, how to run standalone)
lives in each service's own README, linked below. Trace propagation model (HTTP + Kafka,
OpenTelemetry) is documented in [correlation-engine/README.md](correlation-engine/README.md),
since that's what the Correlation Engine's `L3` strategy actually depends on.

## Services

| Service | Port | Role | Details |
|---------|------|------|---------|
| [api-gateway](api-gateway/README.md) | 8080 | HTTP entry point, routes `/api/*` | [README](api-gateway/README.md) |
| [order-service](order-service/README.md) | 8081 | Creates order, publishes `OrderCreated` | [README](order-service/README.md) |
| [payment-service](payment-service/README.md) | 8082 | Processes payment, publishes `PaymentCompleted` / `PaymentFailed` | [README](payment-service/README.md) |
| [inventory-service](inventory-service/README.md) | 8083 | Reserves stock, publishes `StockReserved` / `StockFailed` | [README](inventory-service/README.md) |
| [notification-service](notification-service/README.md) | 8084 | Sends notification, publishes `NotificationSent` | [README](notification-service/README.md) |
| [audit-service](audit-service/README.md) | 8085 | Consumes all business topics, stores ground truth | [README](audit-service/README.md) |
| [correlation-engine](correlation-engine/README.md) | — | Reconstructs transactions from telemetry, scores vs. ground truth | [README](correlation-engine/README.md) |
| Kafka | 9092 | Async messaging | |
| PostgreSQL | 5433 | Per-service schemas + audit storage | |
| OpenTelemetry Collector | 4318 | OTLP ingest | |
| Jaeger | 16686 | Trace UI | |

## Business flow

**Successful path:**

```
OrderCreated → PaymentCompleted → StockReserved → NotificationSent
```

**Failure paths:**

```
OrderCreated → PaymentFailed
OrderCreated → PaymentCompleted → StockFailed
```

## Event contract

Every business event carries the same metadata envelope: `eventId`, `eventType`,
`eventVersion`, `transactionId`, `correlationId`, `causationId`, `sourceService`, `occurredAt`,
plus a payload specific to the event type. **`causationId` is ground truth metadata** — the
Correlation Engine must never read it for reconstruction.

Per-event payload schemas live with the service that publishes them (linked in the table above).

## Quick start

Prerequisites: Docker, Docker Compose.

```bash
docker compose down -v
docker compose up --build
```

Wait until all services are healthy (may take several minutes on first build).

| UI / endpoint | URL |
|---------------|-----|
| API Gateway | http://localhost:8080 |
| Jaeger | http://localhost:16686 |
| Kafka UI | http://localhost:8086 |

## Run demo

```bash
./scripts/demo.sh
```

Manual steps:

1. Start the stack (`docker compose up --build`).
2. Create an order:

```bash
curl -X POST http://localhost:8080/api/orders \
  -H "Content-Type: application/json" \
  -d '{"userId":"user-1","productId":"prod-001","quantity":1,"amount":99.99}'
```

3. Note `transactionId` from the response.
4. Verify ground truth:

```bash
curl http://localhost:8080/api/audit/events/by-transaction/{transactionId}
```

5. Open Jaeger (http://localhost:16686), search by service `api-gateway` or `order-service`, find a trace spanning HTTP and Kafka hops.

## Ground truth

`audit-service` subscribes to all business Kafka topics and persists the observed event chain
as the **ground truth graph** used to score reconstruction quality. Details:
[audit-service/README.md](audit-service/README.md).

## Correlation Engine

[`correlation-engine`](correlation-engine/README.md) reconstructs business transactions from
telemetry alone — without ever reading `causationId` — and scores the result against
`audit-service`'s ground truth. It evaluates a signal-richness ladder (L0 temporal baseline, L1
grouped-temporal, L3 full trace signal) against three questions:

| Question | Headline result |
|---|---|
| RQ1 — does grouping survive concurrency? | L1/L3 (grouped by `transactionId`) stay at 100% F1 up to N=25 concurrent orders; ungrouped L0 collapses to 38.7% F1. |
| RQ2 — does grouping survive multiple same-type events per transaction? | On multi-item orders, L1's timestamp-only tiebreak degrades to 58.8% mean F1 at 8 items; L3's trace-topology signal stays far ahead at 94.5% mean F1 and never loses to L1 across 100 trials. |
| RQ3 — does it survive telemetry loss? | L3 degrades gracefully under random span loss (100% → 56.5% F1 at 30% loss) and loses exactly the edges tied to a dropped event type under structural loss. |

Full methodology: [docs/research.md](docs/research.md).
Curated results: [docs/results.md](docs/results.md). Raw per-scenario/per-trial data:
[results/raw/](results/raw/).

Reproduce it end-to-end (stack must already be running):

```bash
./scripts/run-evaluation.sh
```

This drives the demo scenarios plus N=1/5/10/25 concurrent runs, collects telemetry
independently via its own Kafka consumer group, and regenerates `docs/results.md` and
`results/raw/*`.

## Project status

| Component | Status |
|-----------|--------|
| Event-driven order saga | Implemented |
| Business event metadata + Kafka headers | Implemented |
| audit-service ground truth | Implemented |
| Docker Compose reproducible stack | Implemented |
| OpenTelemetry HTTP + Kafka tracing | Implemented |
| Transactional outbox pattern (all 4 producing services) | Implemented |
| Correlation Engine (L0/L1/L3 signal ladder, concurrency curve, intra-transaction ambiguity, telemetry-loss sweep) | Implemented |
| Precision / Recall / F1 / Coverage evaluation | Implemented |
| Structured JSON logs (ECS format, trace + business ID correlation) | Implemented |

## Experiments

| Scenario | Script | Status |
|----------|--------|--------|
| Success path | `./scripts/demo.sh` | Verified |
| Payment failure (`payment.simulation.mode=failure`) | `./scripts/demo-payment-failure.sh` | Verified |
| Stock failure (unknown product / insufficient stock) | `./scripts/demo-stock-failure.sh` | Verified |
| Concurrent transactions (N parallel orders, no cross-contamination) | `./scripts/demo-concurrent.sh` | Verified |
| Intra-transaction ambiguity (multi-item order → N StockReserved/NotificationSent) | `./scripts/demo-multi-item.sh` | Verified |
| Reconstruction evaluation vs ground truth | `./scripts/run-evaluation.sh` | Verified — see [docs/results.md](docs/results.md) |
| Broken trace context | — | Not implemented |
