#!/usr/bin/env bash
set -euo pipefail

GATEWAY_URL="${GATEWAY_URL:-http://localhost:8080}"

echo "==> Creating order for an unknown product (expect StockFailed: PRODUCT_NOT_FOUND)"

RESPONSE=$(curl -sf -X POST "${GATEWAY_URL}/api/orders" \
  -H "Content-Type: application/json" \
  -d '{
    "userId": "user-demo",
    "items": [
      {"productId": "prod-does-not-exist", "quantity": 1}
    ],
    "amount": 19.99
  }')

echo "${RESPONSE}" | python3 -m json.tool 2>/dev/null || echo "${RESPONSE}"

TRANSACTION_ID=$(echo "${RESPONSE}" | python3 -c "import sys,json; print(json.load(sys.stdin)['transactionId'])")

echo ""
echo "==> Waiting for audit ground truth (up to 30s)..."
AUDIT="[]"
for i in $(seq 1 15); do
  AUDIT=$(curl -sf "${GATEWAY_URL}/api/audit/events/by-transaction/${TRANSACTION_ID}" 2>/dev/null || echo "[]")
  COUNT=$(echo "${AUDIT}" | python3 -c "import sys,json; print(len(json.load(sys.stdin)))" 2>/dev/null || echo "0")
  if [[ "${COUNT}" -ge 3 ]]; then
    break
  fi
  sleep 2
done

echo "${AUDIT}" | python3 -m json.tool

TYPES=$(echo "${AUDIT}" | python3 -c "import sys,json; print([e['eventType'] for e in json.load(sys.stdin)])")
echo ""
echo "==> Event chain: ${TYPES}"
echo "TXN_ID=${TRANSACTION_ID}"

if [[ "${TYPES}" == *"OrderCreated"* && "${TYPES}" == *"PaymentCompleted"* && "${TYPES}" == *"StockFailed"* && "${TYPES}" != *"NotificationSent"* ]]; then
  echo "==> OK: chain stopped at StockFailed as expected (OrderCreated -> PaymentCompleted -> StockFailed)"
  exit 0
else
  echo "==> WARNING: unexpected chain, check inventory-service logs"
  exit 1
fi
