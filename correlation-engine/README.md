# correlation-engine

Reconstructs business transactions from telemetry alone — without ever reading `causationId` —
and scores the result against `audit-service`'s ground truth. Research methodology and results:
[../docs/research.md](../docs/research.md), [../docs/results.md](../docs/results.md).

## Signals: allowed vs forbidden

| Signal | Allowed? |
|---|---|
| `transactionId` grouping, `correlationId`, `eventId`/`eventType`/`occurredAt` | Yes |
| Kafka topic, key, headers (except causation) | Yes |
| OTel `traceId`, span parent/child, links | Yes |
| Structured log fields (`traceId`/`spanId` via Micrometer Tracing, business IDs via MDC) | Yes |
| **`causationId`** | **No — ground truth only, read by `audit-service`, never by a strategy** |

## Trace propagation model it depends on

The `L3-full-signal` strategy reads real OpenTelemetry span topology, which depends on how the
business services propagate trace context:

- **HTTP** (W3C Trace Context): `api-gateway` creates the entry span; the `traceparent` header
  propagates automatically to `order-service`.
- **Kafka**: each producer injects the current OTel context into message headers (`traceparent`,
  `tracestate`) alongside business headers; each consumer extracts it and continues the same
  trace. Enabled via Spring Kafka Micrometer Observation
  (`spring.kafka.template/listener.observation-enabled`).
- Business context (`transactionId`, `correlationId`, `eventId`) and trace context (`traceId`,
  `spanId`, `traceparent`) are separate layers that may correlate empirically but must not be
  equated or substituted.

Spans are collected from Jaeger; OTLP export goes services → OpenTelemetry Collector
(`:4318` HTTP) → Jaeger (`:16686` UI).

## Code layout

| Package | Responsibility |
|---|---|
| `collect/` | Pulls observed events from Kafka |
| `groundtruth/` | Builds the reference causal graph from `audit-service` |
| `strategy/` | S0/L1/L2/L3 reconstruction strategies + telemetry-loss simulation |
| `eval/` | Runs strategies against scenarios, computes Coverage/Precision/Recall/F1 |
| `report/` | Writes `docs/results.md` and `results/raw/*` |
| `model/` | Shared domain types (observed events, causal graph) |

## Run

Standalone (stack must already be running, scenarios file already populated):

```bash
./mvnw compile exec:java -Dexec.args="data/scenarios.txt ../docs/results.md ../results/raw"
```

Full pipeline (10 repetitions per family, matching the saved experiment volume):

```bash
REPLICATES=10 ../scripts/run-evaluation.sh
```
