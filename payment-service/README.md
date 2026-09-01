# payment-service

Role: processes payment for an order and publishes the outcome.

Port: 8082

## Publishes

### PaymentCompleted (`payments.completed`)

`eventVersion: 2` — payment happens once for the whole order; `items` is the same list passed
through unchanged from `OrderCreated`. `causationId` = `eventId` of the triggering `OrderCreated`.

| Payload field | Type |
|---|---|
| `orderId`, `userId`, `paymentId`, `amount` | various |
| `items` | `[{productId: String, quantity: Integer}]` |
| `status` | `COMPLETED` |

### PaymentFailed (`payments.failed`)

| Payload field | Type |
|---|---|
| `orderId`, `paymentId`, `amount`, `status` | various |
| `failureReason` | enum |

Simulate a failure with `payment.simulation.mode=failure`.

## Consumes

`OrderCreated` (`orders.created`).

## Run standalone

```bash
./mvnw spring-boot:run
```

Requires Kafka and PostgreSQL (see repo root `docker compose up`).
