# api-gateway

Role: HTTP entry point. Routes `/api/*` to the business services; no domain logic, no events.

Port: 8080

## Routes

| Path prefix | Target service |
|-------------|----------------|
| `/api/orders/**` | order-service |
| `/api/payments/**` | payment-service |
| `/api/inventory/**` | inventory-service |
| `/api/notifications/**` | notification-service |
| `/api/audit/**` | audit-service |

## Run standalone

```bash
./mvnw spring-boot:run
```

Requires the downstream services it routes to (or the full stack via `docker compose up`).
