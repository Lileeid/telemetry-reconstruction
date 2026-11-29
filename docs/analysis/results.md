# Alibaba reconstruction results

Summary automatically assembled from the saved CSVs by `make -C analysis report`. Reading this page does not require running the experiments. [Reproduction instructions](../../analysis/README.md), [strategy code](../../analysis/src/recon/strategies_alibaba.py), [ML code](../../analysis/src/recon/l2_ml.py).

## Data and conditions

Sample `data/alibaba/raw/2022-shuffled-sample-traces-large.csv.gz`: 133,554 traces, 682,009 merged nodes. Calibration: 66,349 traces; test: 67,205. RQ1-RQ3 use the test split; ML and paired statistical comparisons use the full set with grouped ML validation. So numbers from different experiments cannot be directly treated as a comparison on the same sample.

Sources: [data summary](../../analysis/results/eda/summary.csv), [cleaning log](../../analysis/results/cleaning_log.csv), [configs](../../analysis/configs/). On Alibaba, L3 uses the `rpc_id` hierarchy, which coincides with ground truth: it is a structural upper bound for the loss analysis, not an independent check of reconstruction.

## RQ1: controlled concurrency

Micro-F1 over all edges of all repeats at each level. The overlap window and repeat count are set by the RQ1 config.

| N | Strategy | Repeats | Micro-F1 |
| --- | --- | --- | --- |
| 1 | S0-occupancy | 100 | 38.4% |
| 1 | S0-no-occupancy | 100 | 82.4% |
| 1 | L1 | 100 | 100.0% |
| 1 | L2 | 100 | 100.0% |
| 5 | S0-occupancy | 100 | 39.2% |
| 5 | S0-no-occupancy | 100 | 75.7% |
| 5 | L1 | 100 | 100.0% |
| 5 | L2 | 100 | 100.0% |
| 10 | S0-occupancy | 100 | 39.3% |
| 10 | S0-no-occupancy | 100 | 74.9% |
| 10 | L1 | 100 | 99.9% |
| 10 | L2 | 100 | 99.9% |
| 25 | S0-occupancy | 100 | 39.5% |
| 25 | S0-no-occupancy | 100 | 72.7% |
| 25 | L1 | 100 | 99.9% |
| 25 | L2 | 100 | 99.9% |
| 50 | S0-occupancy | 100 | 39.5% |
| 50 | S0-no-occupancy | 100 | 72.1% |
| 50 | L1 | 100 | 100.0% |
| 50 | L2 | 100 | 100.0% |
| 100 | S0-occupancy | 100 | 39.4% |
| 100 | S0-no-occupancy | 100 | 71.9% |
| 100 | L1 | 100 | 100.0% |
| 100 | L2 | 100 | 100.0% |

[Full table, including macro-F1 and CI](../../analysis/results/rq1_controlled_overlap.csv). Mean macro-F1 here is computed over repeats, each of which combines N traces.

## RQ2: parent-selection ambiguity

Micro-F1 by bin of compatible-candidate count.

| Candidates | Nodes | L1 | L2 | L2+inst |
| --- | --- | --- | --- | --- |
| 1 | 182779 | 83.0% | 86.0% | 85.0% |
| 2 | 51337 | 65.7% | 64.5% | 66.4% |
| 3-4 | 17347 | 36.8% | 37.8% | 43.2% |
| 5-8 | 6223 | 36.9% | 35.8% | 47.9% |
| 9+ | 8923 | 39.2% | 37.5% | 54.0% |

[Full table and CI](../../analysis/results/rq2_ambiguity.csv). On a rerun the runner also computes Random-compatible; the original saved measurements include only L1, L2 and L2+inst.

## RQ3: telemetry loss

Nodes are dropped entirely at random; the ground truth stays complete. Micro-F1 aggregates edges across seeds.

| Loss | Seeds | Strategy | Precision | Recall | F1 |
| --- | --- | --- | --- | --- | --- |
| p=0 | 1 | L3-strict | 100.0% | 100.0% | 100.0% |
| p=0 | 1 | L3-fallback | 99.9% | 100.0% | 100.0% |
| p=0 | 1 | L2 | 80.3% | 74.9% | 77.5% |
| p=0 | 1 | L1 | 80.6% | 70.1% | 75.0% |
| p=0.05 | 30 | L3-strict | 100.0% | 90.3% | 94.9% |
| p=0.05 | 30 | L3-fallback | 98.1% | 90.3% | 94.0% |
| p=0.05 | 30 | L2 | 79.1% | 67.8% | 73.0% |
| p=0.05 | 30 | L1 | 79.7% | 63.6% | 70.7% |
| p=0.1 | 30 | L3-strict | 100.0% | 80.9% | 89.5% |
| p=0.1 | 30 | L3-fallback | 96.2% | 80.9% | 87.9% |
| p=0.1 | 30 | L2 | 77.9% | 60.9% | 68.4% |
| p=0.1 | 30 | L1 | 78.7% | 57.3% | 66.3% |
| p=0.2 | 30 | L3-strict | 100.0% | 64.0% | 78.1% |
| p=0.2 | 30 | L3-fallback | 92.5% | 64.0% | 75.7% |
| p=0.2 | 30 | L2 | 75.8% | 48.6% | 59.2% |
| p=0.2 | 30 | L1 | 76.6% | 45.8% | 57.3% |
| p=0.3 | 30 | L3-strict | 100.0% | 49.3% | 66.0% |
| p=0.3 | 30 | L3-fallback | 88.8% | 49.3% | 63.4% |
| p=0.3 | 30 | L2 | 74.1% | 38.1% | 50.3% |
| p=0.3 | 30 | L1 | 74.6% | 35.6% | 48.2% |

[Full table, structural loss and intervals](../../analysis/results/rq3_telemetry_loss.csv). L3-fallback cannot recover a removed true parent: picking another observed node instead adds a false edge.

## L2-ML: quality and generalization

Out-of-fold results; fold count is in `l2_ml.yaml`. `n_pairs` is the number of candidate-child pairs, not the number of traces.

| CV grouping | Model | Pairs | Top-1 | Edge F1 |
| --- | --- | --- | --- | --- |
| by_trace | logreg | 1186618 | 83.6% | 82.4% |
| by_trace | hgb | 1186618 | 85.0% | 83.8% |
| by_service | logreg | 1186618 | 83.0% | 81.8% |
| by_service | hgb | 1186618 | 78.4% | 77.3% |

[CV by trace](../../analysis/results/l2_ml_cv_by_trace.csv), [CV by service](../../analysis/results/l2_ml_cv_by_service.csv), including ambiguity bins. CV by service evaluates transfer to services absent from training.

## Ablation and ML sanity checks

| Feature group | Top-1 |
| --- | --- |
| time | 80.4% |
| time_interaction | 80.2% |
| time_instance | 82.2% |
| time_transitions | 82.9% |
| all | 85.1% |

[Ablation](../../analysis/results/l2_ml_ablation.csv), [permutation importance](../../analysis/results/l2_ml_permutation_importance.csv).

| Real labels | Shuffled labels | Nearest candidate |
| --- | --- | --- |
| 85.6% | 36.8% | 75.7% |

[Label-shuffle check](../../analysis/results/l2_ml_leakage_check.csv). This is a separate validation split; its Top-1 is not the final CV estimate.

## Statistical comparisons

| Pair | Test | n | Effect | p after Holm |
| --- | --- | --- | --- | --- |
| L1 vs L2 | mcnemar | 36589 | -0.0351 | below float64 precision |
| L1 vs L2 | wilcoxon | 133554 | 0.0000 | below float64 precision |
| L2 vs L2+inst | mcnemar | 17211 | -0.0024 | 6.87e-21 |
| L2 vs L2+inst | wilcoxon | 133554 | 0.0000 | 3.78e-69 |
| L2+inst vs L2-ML | mcnemar | 62871 | -0.0895 | below float64 precision |
| L2+inst vs L2-ML | wilcoxon | 133554 | 0.0000 | below float64 precision |

[Paired tests](../../analysis/results/phase6_paired_tests.csv), [error regression and odds ratios](../../analysis/results/phase6_logistic_regression.csv). For McNemar, `n` is the number of discordant nodes, and effect is the change in error rate of the second strategy relative to the first. For Wilcoxon, `n` is the number of traces, and effect is the median paired F1 difference; a zero median does not rule out a significant difference in distributions. Zero p-values in the CSV reflect numeric rounding, not a mathematically zero probability.
