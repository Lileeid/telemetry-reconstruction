# Reconstruction Method

> **Status:** implemented as `correlation-engine` (see [../correlation-engine](../correlation-engine)) and evaluated
> against ground truth across a background signal-richness ladder (L0, L1, L3), a concurrency
> curve (N=1/5/10/25), an intra-transaction ambiguity scenario (multi-item orders), and a
> telemetry-loss sweep (random + structural). Results: [results.md](results.md).

## Research statement

Business transaction is reconstructed as a **directed graph** whose vertices are observed business events, and whose causal edges are inferred from a combination of correlation signals from OpenTelemetry traces, Kafka messages, and structured application logs.

## Two distinct problems

### 1. Transaction grouping

**Question:** Which observed events belong to the same business transaction?

For the first version of the Correlation Engine, using **`transactionId`** for grouping is acceptable.

### 2. Causal reconstruction

**Question:** Which event caused the next event?

Causal edges must be reconstructed **without using `causationId`**.

`causationId` is available only in ground truth (via `audit-service`) for building the reference graph and for evaluation.

## Pipeline

```
OBSERVED DATA
  OpenTelemetry traces
        +
  Kafka messages / metadata
        +
  structured application logs
        |
        v
  normalization
        |
        v
  transaction grouping
        |
        v
  candidate business events
        |
        v
  correlation rules
        |
        v
  RECONSTRUCTED GRAPH
```

Separately:

```
audit-service → GROUND TRUTH GRAPH
```

Evaluation:

```
RECONSTRUCTED GRAPH  vs  GROUND TRUTH GRAPH
        → Coverage
        → Edge Precision
        → Edge Recall
        → F1
```

## Implemented strategies

Rather than a single algorithm, `correlation-engine` implements and evaluates a background
signal-richness ladder plus two research questions framed as orthogonal stress axes: does
grouping-based reconstruction hold up under concurrency, and does it hold up once a single
transaction stops being simple (multiple same-type events, or degraded telemetry)?

### Background — signal-richness ladder (L0, L1, L3)

| Strategy | Signal used |
|---|---|
| **L0 - temporal baseline** | Event type + `occurredAt` only. No `transactionId`, no trace context - simulates a system with nothing but plain timestamped log lines. Greedily matches each event to the nearest still-unclaimed event of the required predecessor type, globally (no per-transaction grouping). |
| **L1 - grouped temporal** | Groups by `transactionId`, then orders causal edges by `occurredAt` within the group. No trace context at all. |
| **L3 - full signal** | Groups by `transactionId`, then infers causal edges from OpenTelemetry span parent/child topology (a directly-follows-graph read off the trace tree) - `causationId` is never touched. |

On the ladder's isolated, single-item scenarios, L0 reaches 100% F1 too but collapses under
concurrency (see RQ1); L1 and L3 both hold at 100% F1 there - grouping is the dominant factor,
and the specific causal-ordering signal (timestamp order vs. trace topology) adds no *measured*
marginal value. That result does **not** generalize on its own, though - every scenario in this
ladder has at most one event of a given type per transaction, so L1's within-group filter never
actually has to disambiguate between competing same-type candidates. Whether trace topology earns
its keep once that assumption breaks is exactly RQ2, not something this ladder can answer by
itself. (An earlier version of this table also carried an "L2 - trace-only grouping" strategy,
grouping by `traceId` instead of `transactionId`; it was retired once L3 subsumed anything it
could show.) Full numbers: [results.md](results.md).

### RQ1 — does grouping survive concurrency?

Re-running the ladder at N=1/5/10/25 concurrent orders isolates the effect of cross-transaction
interference. L0 (ungrouped) collapses sharply as N grows - not perfectly monotonic, since real
request-arrival timing under load isn't deterministic run to run, but the drop relative to N=1 is
stark either way - because its global nearest-neighbor matching starts stealing predecessor events
across unrelated orders. Both grouped strategies (L1/L3) stay flat at 100% F1 regardless of N -
grouping by `transactionId` fully isolates one transaction's events from another's. Full numbers:
[results.md](results.md).

### RQ2 — intra-transaction ambiguity: is grouping still enough once a transaction contains multiple events of the same type?

RQ2 checks whether grouping by transaction is still enough when the same event type appears
several times inside one transaction.

A multi-item order creates multiple `StockReserved` and `NotificationSent` events. `GroupedTemporalStrategy` 
then has to choose between several same-type predecessors and may attach a notification to the most recent reservation 
rather than to the one that actually caused it. 
L3 avoids this ambiguity by using OpenTelemetry trace ancestry instead of timestamp proximity.

### Methodology

We run 20 sequential trials for each order size:

N = 1, 2, 3, 5, 8
100 orders total

Only one order is active at a time, so the experiment isolates ambiguity inside a single transaction rather than 
cross-transaction concurrency. N = 1 is the control case, where only one valid predecessor exists.

At N=1, all strategies are stable because there is no ambiguity. For N≥2, L1 starts making incorrect same-type 
matches and degrades as the number of items grows. L3 remains consistently more accurate because it reconstructs 
causality from trace relationships rather than event timing.

L3 beats L1 in every ambiguous trial. Full per-level and per-trial results are available in [results.md](results.md).

### RQ3 — does it survive telemetry loss?

L3 was re-run against `SpanLossSimulator`, which drops spans either randomly (per-trace seeded,
so results are reproducible) or structurally (all spans belonging to one specific event type,
modeling an instrumentation gap for that event rather than transient network loss).

- **Random loss**: F1 degrades as loss probability increases. The trend is monotonic in the
  aggregate, but this is a single seeded run per loss level, not averaged over repeated trials -
  the per-scenario data shows real non-smoothness (e.g. the `success` scenario's small 3-edge
  chain hits 0% recall at 20-30% loss in this run), so read the aggregate curve as one sample path
  rather than a precise, reproducible-in-shape curve.
- **Structural loss**: dropping all spans for one event type (e.g. `PaymentCompleted`) breaks
  *exactly* the causal edges that depended on that event's own span, and no others. This mirrors a
  real span-loss failure mode encountered earlier in this project's own development: killing a
  service container with `docker rm -f` mid-export dropped its producer span rather than letting
  it flush, breaking reconstruction for exactly the downstream edge that depended on it (fixed by
  using `docker stop` instead, which lets the OTel batch exporter's shutdown hook flush - see the
  `cleanup()` step in `scripts/demo-payment-failure.sh`).

Full per-scenario metrics for all three RQs: [results.md](results.md).

A signal-fusing strategy (trace topology + Kafka partition/key adjacency) was considered but not
built: L1 and L3 already reach 100% F1 on every loss-free, single-item-per-type scenario, so there
was no scenario to demonstrate incremental value on. RQ2's ambiguity scenario is the first place
that could change, if its results ever showed fusion beating L3 alone.

## Allowed vs forbidden inputs for Correlation Engine

| Signal | Allowed for reconstruction? |
|--------|-------------------------------|
| `transactionId` | Yes (grouping, v1) |
| `correlationId` | Yes |
| `eventId`, `eventType`, `occurredAt` | Yes |
| Kafka topic, key, headers (except causation) | Yes |
| OTel `traceId`, span parent/child, links | Yes |
| Structured log fields | Yes |
| **`causationId`** | **No — ground truth only** |

## Business context vs trace context

| Business | Trace |
|----------|-------|
| `transactionId` | `traceId` |
| `eventId` | `spanId` |
| `correlationId` | `traceparent` |



