#!/usr/bin/env bash
set -euo pipefail

GATEWAY_URL="${GATEWAY_URL:-http://localhost:8080}"
ITEMS="${ITEMS:-3}"

ITEMS_JSON=$(python3 -c "
import json
items = [{'productId': f'prod-{i:03d}', 'quantity': 1} for i in range(1, ${ITEMS} + 1)]
print(json.dumps(items))
")

echo "==> Creating ${ITEMS}-item order via API Gateway: ${GATEWAY_URL}/api/orders"

RESPONSE=$(curl -sf -X POST "${GATEWAY_URL}/api/orders" \
  -H "Content-Type: application/json" \
  -d "{\"userId\": \"user-demo-multi\", \"items\": ${ITEMS_JSON}, \"amount\": 9.99}")

ORDER_ID=$(echo "${RESPONSE}" | python3 -c "import sys,json; print(json.load(sys.stdin)['orderId'])" 2>/dev/null || true)
TRANSACTION_ID=$(echo "${RESPONSE}" | python3 -c "import sys,json; print(json.load(sys.stdin)['transactionId'])" 2>/dev/null || true)
CORRELATION_ID=$(echo "${RESPONSE}" | python3 -c "import sys,json; print(json.load(sys.stdin)['correlationId'])" 2>/dev/null || true)

echo "    orderId=${ORDER_ID:-N/A} transactionId=${TRANSACTION_ID:-N/A} correlationId=${CORRELATION_ID:-N/A}"

# 1 OrderCreated + 1 PaymentCompleted + ITEMS StockReserved + ITEMS NotificationSent
EXPECTED_COUNT=$((2 * ITEMS + 2))

if [[ -n "${TRANSACTION_ID:-}" ]]; then
  echo "==> Waiting for audit ground truth (${EXPECTED_COUNT} events expected)..."
  for i in $(seq 1 30); do
    AUDIT=$(curl -sf "${GATEWAY_URL}/api/audit/events/by-transaction/${TRANSACTION_ID}" 2>/dev/null || true)
    COUNT=$(echo "${AUDIT}" | python3 -c "import sys,json; print(len(json.load(sys.stdin)))" 2>/dev/null || echo "0")
    if [[ "${COUNT}" -ge "${EXPECTED_COUNT}" ]]; then
      echo "    audit events recorded: ${COUNT}/${EXPECTED_COUNT}"
      break
    fi
    sleep 1
  done
fi

echo "TXN_ID=${TRANSACTION_ID:-}"
