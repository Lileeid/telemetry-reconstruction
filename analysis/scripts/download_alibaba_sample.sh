#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
RAW_DIR="${ROOT_DIR}/data/alibaba/raw"
CASPER_COMMIT="14ce665378d61628f8e709a84868e1fc8c5663a5"
BASE_URL="https://raw.githubusercontent.com/docc-lab/casper/${CASPER_COMMIT}/sample-data"

mkdir -p "${RAW_DIR}"

download() {
  local filename="$1"
  if [[ -f "${RAW_DIR}/${filename}" ]]; then
    echo "==> Reusing ${filename}"
    return
  fi
  echo "==> Downloading ${filename}"
  curl --fail --show-error --location --retry 3 \
    -o "${RAW_DIR}/${filename}" "${BASE_URL}/${filename}"
}

download "2022-shuffled-sample-traces-large.csv.gz"

echo "==> Done. Files in ${RAW_DIR}:"
ls -la "${RAW_DIR}"
