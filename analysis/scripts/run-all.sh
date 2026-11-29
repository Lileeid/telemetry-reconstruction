#!/usr/bin/env bash
set -euo pipefail

ANALYSIS_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PYTHON_BIN="${1:-${ANALYSIS_DIR}/.venv/bin/python}"
cd "${ANALYSIS_DIR}"

if [[ ! -x "${PYTHON_BIN}" ]]; then
  echo "Python environment missing; run make -C analysis venv first." >&2
  exit 1
fi

export PYTHONUNBUFFERED=1
# Avoid excessive OpenMP/BLAS threads on machines with many cores.
export OMP_NUM_THREADS="${OMP_NUM_THREADS:-4}"
export OPENBLAS_NUM_THREADS="${OPENBLAS_NUM_THREADS:-4}"
export MKL_NUM_THREADS="${MKL_NUM_THREADS:-4}"

bash scripts/download_alibaba_sample.sh
echo "==> Cleaning report and EDA (rebuild intermediate tables)"
"${PYTHON_BIN}" scripts/report_cleaning_log.py data/alibaba/raw/2022-shuffled-sample-traces-large.csv.gz
"${PYTHON_BIN}" scripts/report_eda.py configs/eda.yaml
"${PYTHON_BIN}" scripts/report_l2_thresholds.py results/eda/nesting_violations.csv

if [[ -f data/alibaba/parquet/nodes_merged.parquet ]]; then
  mv data/alibaba/parquet/nodes_merged.parquet data/alibaba/parquet/nodes_merged.previous.parquet
fi

for experiment in rq1_controlled_overlap rq2_ambiguity rq3_telemetry_loss l2_ml phase6_stats; do
  echo "==> Experiment: ${experiment}"
  "${PYTHON_BIN}" "experiments/run_${experiment}.py" "configs/${experiment}.yaml"
done

"${PYTHON_BIN}" scripts/report_alibaba_results.py
echo "==> Done: results/*.csv and ../docs/analysis/results.md"
