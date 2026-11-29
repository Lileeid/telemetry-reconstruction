# Transaction Reconstruction Analysis

Package for processing Alibaba MSCallGraph v2022 and comparing reconstruction strategies.
Docker and a running microservice stand are not required.

## View without running anything

[Alibaba results overview](../docs/analysis/results.md) — RQ1-RQ3, ML, ablation and
statistical-test tables, no installation needed.

## Reproduction

```bash
make -C analysis reproduce
```

Requires Python 3.10-3.12 (dependency versions pinned in `requirements.txt`) and internet
access for the first download. For individual steps, see `Makefile` and `scripts/run-all.sh`.

EDA is a required prerequisite for RQ2 and the statistical analysis: their input
`ambiguity.csv`/`concurrency.csv`/`nesting_violations.csv` are not stored in Git and simply
don't exist without it.

A rerun overwrites `analysis/results/` and `docs/analysis/results.md`; the previous merged-node
cache is not deleted, it's kept as `nodes_merged.previous.parquet`. OpenMP/BLAS thread count
defaults to four (`OMP_NUM_THREADS`, `OPENBLAS_NUM_THREADS`, `MKL_NUM_THREADS`).
