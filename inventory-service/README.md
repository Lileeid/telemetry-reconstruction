# inventory-service

Role: reserves stock for a completed payment and publishes the outcome.

Port: 8083

## Publishes

### StockReserved (`stock.reserved`)

`eventVersion: 1` — still a single-item event: for a multi-item order, one `StockReserved` (or
`StockFailed`) is published **per line item**, all sharing the order's `transactionId` and all
caused by the same `PaymentCompleted` `eventId`.

| Payload field | Type |
|---|---|
| `orderId`, `paymentId`, `reservationId`, `userId`, `productId`, `quantity` | various |
| `status` | `RESERVED` |

### StockFailed (`stock.failed`)

| Payload field | Type |
|---|---|
| `orderId`, `paymentId`, `reservationId`, `productId`, `quantity` | various |
| `failureReason` | enum |

Triggered by an unknown product or insufficient stock.

## Consumes

`PaymentCompleted` (`payments.completed`).

## Run standalone

```bash
./mvnw spring-boot:run
```

Requires Kafka and PostgreSQL (see repo root `docker compose up`).
