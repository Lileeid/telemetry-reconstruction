package com.example.correlationengine.eval;

import java.util.List;

public final class SummaryStatistics {

    public record Summary(int count, double mean, double median, double stddev,
                           double min, double p25, double p75, double max) {
    }

    private SummaryStatistics() {
    }

    public static Summary compute(List<Double> values) {
        if (values.isEmpty()) {
            return new Summary(0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0);
        }

        List<Double> sorted = values.stream().sorted().toList();
        int n = sorted.size();

        double mean = sorted.stream().mapToDouble(Double::doubleValue).sum() / n;
        double sumSquaredDeviations = sorted.stream()
                .mapToDouble(v -> (v - mean) * (v - mean))
                .sum();
        // Sample standard deviation (n-1, Bessel's correction): these trials are a sample
        // used to estimate variability of the underlying process, not the whole population.
        double stddev = n < 2 ? 0.0 : Math.sqrt(sumSquaredDeviations / (n - 1));

        return new Summary(
                n,
                mean,
                percentile(sorted, 0.50),
                stddev,
                sorted.get(0),
                percentile(sorted, 0.25),
                percentile(sorted, 0.75),
                sorted.get(n - 1)
        );
    }

    private static double percentile(List<Double> sorted, double fraction) {
        int n = sorted.size();
        if (n == 1) {
            return sorted.get(0);
        }
        double rank = fraction * (n - 1);
        int lowerIndex = (int) Math.floor(rank);
        int upperIndex = (int) Math.ceil(rank);
        if (lowerIndex == upperIndex) {
            return sorted.get(lowerIndex);
        }
        double weight = rank - lowerIndex;
        return sorted.get(lowerIndex) * (1 - weight) + sorted.get(upperIndex) * weight;
    }
}
