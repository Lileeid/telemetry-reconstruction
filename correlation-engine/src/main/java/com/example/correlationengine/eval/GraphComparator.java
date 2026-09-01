package com.example.correlationengine.eval;

import com.example.correlationengine.model.CausalGraph;

import java.util.HashSet;
import java.util.Set;

public final class GraphComparator {

    public record Edge(String predecessorEventId, String successorEventId) {
    }

    public record Metrics(double coverage, double precision, double recall, double f1, int tp, int fp, int fn) {
    }

    public Metrics compare(CausalGraph groundTruth, CausalGraph reconstructed, Set<String> transactionEventIds) {
        long observed = transactionEventIds.stream().filter(reconstructed::contains).count();
        double coverage = transactionEventIds.isEmpty() ? 1.0 : (double) observed / transactionEventIds.size();

        Set<Edge> trueEdges = edgesFor(groundTruth, transactionEventIds);
        Set<Edge> predictedEdges = edgesFor(reconstructed, transactionEventIds);

        Set<Edge> truePositives = new HashSet<>(trueEdges);
        truePositives.retainAll(predictedEdges);
        int tp = truePositives.size();
        int fp = predictedEdges.size() - tp;
        int fn = trueEdges.size() - tp;

        double precision = (tp + fp) == 0 ? (trueEdges.isEmpty() ? 1.0 : 0.0) : (double) tp / (tp + fp);
        double recall = trueEdges.isEmpty() ? 1.0 : (double) tp / (tp + fn);
        double f1 = (precision + recall) == 0 ? 0.0 : 2 * precision * recall / (precision + recall);

        return new Metrics(coverage, precision, recall, f1, tp, fp, fn);
    }

    private Set<Edge> edgesFor(CausalGraph graph, Set<String> transactionEventIds) {
        Set<Edge> edges = new HashSet<>();
        for (String eventId : transactionEventIds) {
            graph.predecessorOf(eventId).ifPresent(predecessor -> edges.add(new Edge(predecessor, eventId)));
        }
        return edges;
    }
}
