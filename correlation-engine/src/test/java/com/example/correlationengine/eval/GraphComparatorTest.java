package com.example.correlationengine.eval;

import com.example.correlationengine.model.CausalGraph;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class GraphComparatorTest {

    private final GraphComparator comparator = new GraphComparator();

    @Test
    void perfectReconstruction_scoresFullMarks() {
        CausalGraph groundTruth = new CausalGraph();
        groundTruth.addRoot("e1");
        groundTruth.addEdge("e1", "e2");
        groundTruth.addEdge("e2", "e3");

        CausalGraph reconstructed = new CausalGraph();
        reconstructed.addRoot("e1");
        reconstructed.addEdge("e1", "e2");
        reconstructed.addEdge("e2", "e3");

        GraphComparator.Metrics metrics = comparator.compare(groundTruth, reconstructed, Set.of("e1", "e2", "e3"));

        assertThat(metrics.coverage()).isEqualTo(1.0);
        assertThat(metrics.precision()).isEqualTo(1.0);
        assertThat(metrics.recall()).isEqualTo(1.0);
        assertThat(metrics.f1()).isEqualTo(1.0);
    }

    @Test
    void wrongPredecessor_countsAsBothFalsePositiveAndFalseNegative() {
        CausalGraph groundTruth = new CausalGraph();
        groundTruth.addRoot("e1");
        groundTruth.addRoot("e2");
        groundTruth.addEdge("e1", "e3");

        CausalGraph reconstructed = new CausalGraph();
        reconstructed.addRoot("e1");
        reconstructed.addRoot("e2");
        reconstructed.addEdge("e2", "e3");

        GraphComparator.Metrics metrics = comparator.compare(groundTruth, reconstructed, Set.of("e1", "e2", "e3"));

        assertThat(metrics.tp()).isZero();
        assertThat(metrics.fp()).isEqualTo(1);
        assertThat(metrics.fn()).isEqualTo(1);
        assertThat(metrics.precision()).isEqualTo(0.0);
        assertThat(metrics.recall()).isEqualTo(0.0);
    }

    @Test
    void missingEvent_reducesCoverageOnly() {
        CausalGraph groundTruth = new CausalGraph();
        groundTruth.addRoot("e1");
        groundTruth.addEdge("e1", "e2");

        CausalGraph reconstructed = new CausalGraph();
        reconstructed.addRoot("e1");

        GraphComparator.Metrics metrics = comparator.compare(groundTruth, reconstructed, Set.of("e1", "e2"));

        assertThat(metrics.coverage()).isEqualTo(0.5);
        assertThat(metrics.recall()).isEqualTo(0.0);
    }
}
