package com.example.correlationengine.eval;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class SummaryStatisticsTest {

    @Test
    void knownValues_computeExpectedMeanMedianStddevAndRange() {
        SummaryStatistics.Summary summary = SummaryStatistics.compute(
                List.of(2.0, 4.0, 4.0, 4.0, 5.0, 5.0, 7.0, 9.0));

        assertThat(summary.count()).isEqualTo(8);
        assertThat(summary.mean()).isCloseTo(5.0, within(1e-9));
        assertThat(summary.median()).isCloseTo(4.5, within(1e-9));
        assertThat(summary.stddev()).isCloseTo(2.13809, within(1e-4));
        assertThat(summary.min()).isEqualTo(2.0);
        assertThat(summary.max()).isEqualTo(9.0);
    }

    @Test
    void identicalValues_haveZeroVariance() {
        SummaryStatistics.Summary summary = SummaryStatistics.compute(List.of(1.0, 1.0, 1.0, 1.0));

        assertThat(summary.mean()).isEqualTo(1.0);
        assertThat(summary.median()).isEqualTo(1.0);
        assertThat(summary.stddev()).isEqualTo(0.0);
        assertThat(summary.min()).isEqualTo(1.0);
        assertThat(summary.max()).isEqualTo(1.0);
    }

    @Test
    void singleValue_hasZeroStddevAndAllStatsEqualToIt() {
        SummaryStatistics.Summary summary = SummaryStatistics.compute(List.of(0.714));

        assertThat(summary.count()).isEqualTo(1);
        assertThat(summary.mean()).isEqualTo(0.714);
        assertThat(summary.median()).isEqualTo(0.714);
        assertThat(summary.stddev()).isEqualTo(0.0);
        assertThat(summary.p25()).isEqualTo(0.714);
        assertThat(summary.p75()).isEqualTo(0.714);
    }

    @Test
    void emptyList_returnsZeroedSummary() {
        SummaryStatistics.Summary summary = SummaryStatistics.compute(List.of());

        assertThat(summary.count()).isZero();
        assertThat(summary.mean()).isEqualTo(0.0);
    }
}
