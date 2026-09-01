#!/usr/bin/env bash
set -euo pipefail

GATEWAY_URL="${GATEWAY_URL:-http://localhost:8080}"

cleanup() {
  echo ""
  echo "==> Restoring payment-service to default (success) simulation mode"
  docker stop payment-service-failure >/dev/null 2>&1 || true
  docker compose up -d payment-service >/dev/null

  echo "==> Waiting for payment-service to report healthy..."
  for i in $(seq 1 30); do
    if docker inspect --format '{{.State.Health.Status}}' payment-service 2>/dev/null | grep -q "healthy"; then
      echo "    payment-service healthy"
      break
    fi
    sleep 2
  done
}
trap cleanup EXIT

echo "==> Switching payment-service to 'failure' simulation mode (temporary one-off container)"
docker compose stop payment-service >/dev/null
docker compose run -d --rm --name payment-service-failure \
  -e PAYMENT_SIMULATION_MODE=failure \
  --no-deps payment-service >/dev/null

echo "==> Waiting for payment-service (failure mode) to start..."
for i in $(seq 1 30); do
  if docker logs payment-service-failure 2>&1 | grep -q "Started PaymentServiceApplication"; then
    break
  fi
  sleep 2
done

echo "==> Creating order via API Gateway (expect PaymentFailed)"
RESPONSE=$(curl -sf -X POST "${GATEWAY_URL}/api/orders" \
  -H "Content-Type: application/json" \
  -d '{
    "userId": "user-demo",
    "items": [
      {"productId": "prod-001", "quantity": 1}
    ],
    "amount": 49.99
  }')

echo "${RESPONSE}" | python3 -m json.tool 2>/dev/null || echo "${RESPONSE}"

TRANSACTION_ID=$(echo "${RESPONSE}" | python3 -c "import sys,json; print(json.load(sys.stdin)['transactionId'])")

echo ""
echo "==> Waiting for audit ground truth (up to 30s)..."
AUDIT="[]"
for i in $(seq 1 15); do
  AUDIT=$(curl -sf "${GATEWAY_URL}/api/audit/events/by-transaction/${TRANSACTION_ID}" 2>/dev/null || echo "[]")
  COUNT=$(echo "${AUDIT}" | python3 -c "import sys,json; print(len(json.load(sys.stdin)))" 2>/dev/null || echo "0")
  if [[ "${COUNT}" -ge 2 ]]; then
    break
  fi
  sleep 2
done

echo "${AUDIT}" | python3 -m json.tool

TYPES=$(echo "${AUDIT}" | python3 -c "import sys,json; print([e['eventType'] for e in json.load(sys.stdin)])")
echo ""
echo "==> Event chain: ${TYPES}"
echo "TXN_ID=${TRANSACTION_ID}"

if [[ "${TYPES}" == *"OrderCreated"* && "${TYPES}" == *"PaymentFailed"* && "${TYPES}" != *"StockReserved"* ]]; then
  echo "==> OK: chain stopped at PaymentFailed as expected (OrderCreated -> PaymentFailed)"
  exit 0
else
  echo "==> WARNING: unexpected chain, check payment-service-failure logs"
  exit 1
fi
