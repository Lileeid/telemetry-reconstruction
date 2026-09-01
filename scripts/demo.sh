#!/usr/bin/env bash
set -euo pipefail

GATEWAY_URL="${GATEWAY_URL:-http://localhost:8080}"
JAEGER_UI="${JAEGER_UI:-http://localhost:16686}"

echo "==> Creating order via API Gateway: ${GATEWAY_URL}/api/orders"

RESPONSE=$(curl -sf -X POST "${GATEWAY_URL}/api/orders" \
  -H "Content-Type: application/json" \
  -d '{
    "userId": "user-demo",
    "items": [
      {"productId": "prod-001", "quantity": 1}
    ],
    "amount": 99.99
  }')

echo "${RESPONSE}" | python3 -m json.tool 2>/dev/null || echo "${RESPONSE}"

ORDER_ID=$(echo "${RESPONSE}" | python3 -c "import sys,json; print(json.load(sys.stdin)['orderId'])" 2>/dev/null || true)
TRANSACTION_ID=$(echo "${RESPONSE}" | python3 -c "import sys,json; print(json.load(sys.stdin)['transactionId'])" 2>/dev/null || true)
CORRELATION_ID=$(echo "${RESPONSE}" | python3 -c "import sys,json; print(json.load(sys.stdin)['correlationId'])" 2>/dev/null || true)

echo ""
echo "==> Business identifiers"
echo "    orderId:       ${ORDER_ID:-N/A}"
echo "    transactionId: ${TRANSACTION_ID:-N/A}"
echo "    correlationId: ${CORRELATION_ID:-N/A}"

if [[ -n "${TRANSACTION_ID:-}" ]]; then
  echo ""
  echo "==> Waiting for audit ground truth (up to 30s)..."
  for i in $(seq 1 15); do
    AUDIT=$(curl -sf "${GATEWAY_URL}/api/audit/events/by-transaction/${TRANSACTION_ID}" 2>/dev/null || true)
    COUNT=$(echo "${AUDIT}" | python3 -c "import sys,json; print(len(json.load(sys.stdin)))" 2>/dev/null || echo "0")
    if [[ "${COUNT}" -ge 4 ]]; then
      echo "    audit events recorded: ${COUNT}"
      echo "${AUDIT}" | python3 -m json.tool 2>/dev/null | head -40
      break
    fi
    sleep 2
  done
fi

echo "TXN_ID=${TRANSACTION_ID:-}"

echo ""
echo "==> Distributed trace"
echo "    Open Jaeger UI: ${JAEGER_UI}"
echo "    Search by service: api-gateway | order-service | payment-service | inventory-service | notification-service"
echo "    Look for a trace spanning HTTP (gateway → order-service) and Kafka hops in one traceId."
echo "    Correlate with business transactionId: ${TRANSACTION_ID:-N/A}"
