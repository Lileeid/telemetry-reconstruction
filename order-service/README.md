# order-service

Role: creates orders and publishes `OrderCreated`, the first event in the saga.

Port: 8081

## Publishes

### OrderCreated (`orders.created`)

`eventVersion: 2` — order-level event; one order can carry multiple line items. First event in
the chain: `causationId = null`.

| Payload field | Type |
|---|---|
| `orderId` | UUID |
| `userId` | String |
| `items` | `[{productId: String, quantity: Integer}]` |
| `amount` | BigDecimal |
| `status` | `CREATED` |

## Consumes

None.

## Run standalone

```bash
./mvnw spring-boot:run
```

Requires Kafka and PostgreSQL (see repo root `docker compose up`).
