#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SCENARIOS_FILE="${ROOT_DIR}/correlation-engine/data/scenarios.txt"
REPORT_FILE="${ROOT_DIR}/docs/results.md"
RAW_DIR="${ROOT_DIR}/results/raw"

mkdir -p "$(dirname "${SCENARIOS_FILE}")"
: > "${SCENARIOS_FILE}"

run_scenario() {
  local label="$1"
  local script="$2"
  echo "==> Running scenario: ${label}"
  "${script}" | tee /dev/stderr | grep '^TXN_ID=' | sed "s/^TXN_ID=/${label}:/" >> "${SCENARIOS_FILE}"
}

run_concurrent_scenario() {
  local n="$1"
  local label="concurrent-n${n}"
  echo "==> Running scenario: ${label}"
  ORDERS="${n}" "${ROOT_DIR}/scripts/demo-concurrent.sh" | tee /dev/stderr \
    | grep '^TXN_ID=' | sed "s/^TXN_ID=/${label}:/" >> "${SCENARIOS_FILE}"
}

run_ambiguity_trial() {
  local n="$1"
  local trial="$2"
  local label="ambiguity-n${n}-t$(printf '%02d' "${trial}")"
  echo "==> Running scenario: ${label}"
  ITEMS="${n}" "${ROOT_DIR}/scripts/demo-multi-item.sh" | tee /dev/stderr \
    | grep '^TXN_ID=' | sed "s/^TXN_ID=/${label}:/" >> "${SCENARIOS_FILE}"
}

run_scenario "success" "${ROOT_DIR}/scripts/demo.sh"
run_scenario "payment-failure" "${ROOT_DIR}/scripts/demo-payment-failure.sh"
run_scenario "stock-failure" "${ROOT_DIR}/scripts/demo-stock-failure.sh"

# RQ1: concurrency as a parameter, not a single binary scenario.
for n in 1 5 10 25; do
  run_concurrent_scenario "${n}"
done

# RQ2: intra-transaction ambiguity across item-count levels, K independent SEQUENTIAL trials
# per level. N=1 is a scientific control: with one item there
# is no ambiguity possible, so both L1 and L3 must score 100% F1 with zero variance there.
for n in 1 2 3 5 8; do
  for t in $(seq 1 20); do
    run_ambiguity_trial "${n}" "${t}"
  done
done

echo "==> Scenarios collected:"
cat "${SCENARIOS_FILE}"

echo "==> Building and running correlation-engine"
(
  cd "${ROOT_DIR}/correlation-engine"
  ./mvnw -q compile exec:java -Dexec.args="${SCENARIOS_FILE} ${REPORT_FILE} ${RAW_DIR}"
)

echo "==> Results written to ${REPORT_FILE}, raw data under ${RAW_DIR}"
