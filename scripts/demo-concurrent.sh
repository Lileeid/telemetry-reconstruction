#!/usr/bin/env bash
set -euo pipefail

GATEWAY_URL="${GATEWAY_URL:-http://localhost:8080}"
ORDERS="${ORDERS:-8}"
TMP_DIR=$(mktemp -d)
trap 'rm -rf "${TMP_DIR}"' EXIT

echo "==> Firing ${ORDERS} concurrent orders via ${GATEWAY_URL}/api/orders"

for i in $(seq 1 "${ORDERS}"); do
  (
    curl -sf -X POST "${GATEWAY_URL}/api/orders" \
      -H "Content-Type: application/json" \
      -d "{\"userId\":\"user-concurrent-${i}\",\"items\":[{\"productId\":\"prod-001\",\"quantity\":1}],\"amount\":$((10 + i)).99}" \
      > "${TMP_DIR}/order-${i}.json"
  ) &
done
wait

echo "==> All ${ORDERS} orders accepted, collecting transaction identifiers"
python3 - "${TMP_DIR}" "${ORDERS}" <<'PYEOF'
import json, sys, os
tmp_dir, n = sys.argv[1], int(sys.argv[2])
txns = []
for i in range(1, n + 1):
    with open(os.path.join(tmp_dir, f"order-{i}.json")) as f:
        data = json.load(f)
        txns.append(data["transactionId"])
with open(os.path.join(tmp_dir, "transaction_ids.txt"), "w") as f:
    f.write("\n".join(txns) + "\n")
print(f"Collected {len(txns)} transactionIds, {len(set(txns))} unique")
PYEOF

echo ""
echo "==> Waiting for audit ground truth to settle (up to 30s)..."
sleep 5

FAIL=0
while IFS= read -r TXN_ID; do
  AUDIT="[]"
  for i in $(seq 1 10); do
    AUDIT=$(curl -sf "${GATEWAY_URL}/api/audit/events/by-transaction/${TXN_ID}" 2>/dev/null || echo "[]")
    COUNT=$(echo "${AUDIT}" | python3 -c "import sys,json; print(len(json.load(sys.stdin)))" 2>/dev/null || echo "0")
    if [[ "${COUNT}" -ge 4 ]]; then
      break
    fi
    sleep 2
  done

  RESULT=$(echo "${AUDIT}" | TXN_ID="${TXN_ID}" python3 -c "
import sys, json, os
txn_id = os.environ['TXN_ID']
events = json.load(sys.stdin)
types = sorted(e['eventType'] for e in events)
correlation_ids = {e['correlationId'] for e in events}
wrong_txn = [e for e in events if e['transactionId'] != txn_id]
expected = sorted(['OrderCreated', 'PaymentCompleted', 'StockReserved', 'NotificationSent'])
ok = (types == expected) and (len(correlation_ids) == 1) and not wrong_txn
print('OK' if ok else 'FAIL', txn_id, types, len(correlation_ids), len(wrong_txn))
")
  echo "    ${RESULT}"
  echo "TXN_ID=${TXN_ID}"
  if [[ "${RESULT}" != OK* ]]; then
    FAIL=1
  fi
done < "${TMP_DIR}/transaction_ids.txt"

echo ""
if [[ "${FAIL}" -eq 0 ]]; then
  echo "==> OK: all ${ORDERS} concurrent transactions isolated correctly, each with a clean 4-event chain and consistent correlationId"
  exit 0
else
  echo "==> WARNING: at least one concurrent transaction did not resolve to the expected clean chain"
  exit 1
fi
