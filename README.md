# Business Transaction Reconstruction in Event-Driven Microservices

Experimental research testbed for studying business transaction reconstruction in event-driven microservices using OpenTelemetry traces, Kafka messages, and application logs. The system implements an order-processing saga with an audit trail used as ground truth for algorithm evaluation, plus an analysis package for industrial Alibaba traces.

## Research problem

In event-driven microservices, a single business transaction is split across asynchronous Kafka messages and multiple services. Reconstructing the full causal chain from runtime telemetry alone is non-trivial because there is no single synchronous call stack.

## Research idea

```
Observed telemetry → reconstructed causal graph → comparison with ground truth (audit-service)
```

See [docs/research.md](docs/research.md) for the method, and [docs/results.md](docs/results.md)
for measured results.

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

Prerequisites: Docker and Docker Compose. Demo scripts also use Bash, curl and Python 3.
Running the Correlation Engine on the host requires JDK 21+; its Maven wrapper downloads Maven and dependencies.

```bash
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
`audit-service`'s ground truth. It evaluates a signal-richness ladder (S0 temporal baseline, L1
grouped-temporal, L2 async latency bound, L3 full trace signal) against three questions:

| Question | Saved result |
|---|---|
| RQ1 — concurrency | At N=25, mean F1 is 24.7% for S0, 100% for L1/L2 and 99.9% for L3. |
| RQ2 — repeated event types | At 8 items, mean F1 is 58.8% for L1/L2 and 97.6% for L3 (10 trials per item-count level). |
| RQ3 — telemetry loss | At 30% random span loss, L3 has 65.9% F1 (seed 42). |

Full methodology: [docs/research.md](docs/research.md).
Curated results: [docs/results.md](docs/results.md). Raw per-scenario/per-trial data:
[results/raw/](results/raw/).

Reproduce it end-to-end (stack must already be running):

```bash
REPLICATES=10 ./scripts/run-evaluation.sh
```

This drives the demo scenarios plus N=1/5/10/25 concurrent runs, collects telemetry
independently via its own Kafka consumer group, and regenerates `docs/results.md` and
`results/raw/*`.


Strategy implementations:

- [Java stand strategies](correlation-engine/src/main/java/com/example/correlationengine/strategy/).
- [Alibaba strategies](analysis/src/recon/strategies_alibaba.py): Random-compatible, S0 with/without occupancy, L1, L2, L2+inst, L3-strict and L3-fallback.
- [L2-ML](analysis/src/recon/l2_ml.py) and [feature generation](analysis/src/recon/ml_features.py): LogisticRegression and HistGradientBoostingClassifier.


```bash
make -C analysis reproduce
```

This creates the Python environment, downloads the sample, regenerates
intermediate EDA tables, calibrates L2, runs the experiments and rebuilds the overview.
It replaces saved analysis results with the new run. See [analysis/README.md](analysis/README.md)
for individual commands, tests and limitations.
