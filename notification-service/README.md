# notification-service

Role: sends a notification for each reserved stock item and publishes the outcome.

Port: 8084

## Publishes

### NotificationSent (`notifications.sent`)

`eventVersion: 1` — one per `StockReserved` event consumed, so a multi-item order produces one
`NotificationSent` per line item, each caused by its own `StockReserved` `eventId`.

| Payload field | Type |
|---|---|
| `orderId`, `paymentId`, `reservationId`, `notificationId`, `userId`, `productId`, `quantity` | various |
| `type`, `status`, `message` | various |

## Consumes

`StockReserved` (`stock.reserved`).

## Run standalone

```bash
./mvnw spring-boot:run
```

Requires Kafka and PostgreSQL (see repo root `docker compose up`).
