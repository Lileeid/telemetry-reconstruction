package com.example.correlationengine.eval;

import com.example.correlationengine.groundtruth.AuditClient;
import com.example.correlationengine.groundtruth.GroundTruthGraphBuilder;
import com.example.correlationengine.model.CausalGraph;
import com.example.correlationengine.model.ObservedEvent;
import com.example.correlationengine.strategy.ReconstructionStrategy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public final class ExperimentRunner {

    public record Scenario(String name, String transactionId) {
    }

    public record ScenarioResult(String scenario, Map<String, GraphComparator.Metrics> metricsByStrategy) {
    }

    public record AggregateResult(String strategy, GraphComparator.Metrics micro) {
    }

    public record ExperimentResult(List<ScenarioResult> perScenario, List<AggregateResult> aggregate) {
    }

    private final AuditClient auditClient;
    private final GroundTruthGraphBuilder groundTruthGraphBuilder = new GroundTruthGraphBuilder();
    private final GraphComparator graphComparator = new GraphComparator();

    public ExperimentRunner(AuditClient auditClient) {
        this.auditClient = auditClient;
    }

    public ExperimentResult run(List<ObservedEvent> allEvents, List<ReconstructionStrategy> strategies,
                                 List<Scenario> scenarios) {
        Map<String, CausalGraph> reconstructedByStrategy = new LinkedHashMap<>();
        for (ReconstructionStrategy strategy : strategies) {
            reconstructedByStrategy.put(strategy.name(), strategy.reconstruct(allEvents));
        }

        List<ScenarioResult> perScenario = scenarios.stream()
                .map(scenario -> evaluateScenario(scenario, reconstructedByStrategy))
                .toList();

        List<AggregateResult> aggregate = strategies.stream()
                .map(strategy -> aggregate(strategy.name(), perScenario))
                .toList();

        return new ExperimentResult(perScenario, aggregate);
    }

    private ScenarioResult evaluateScenario(Scenario scenario, Map<String, CausalGraph> reconstructedByStrategy) {
        List<AuditClient.AuditRecord> auditRecords = auditClient.fetchByTransaction(scenario.transactionId());
        CausalGraph groundTruth = groundTruthGraphBuilder.build(auditRecords);
        var transactionEventIds = auditRecords.stream().map(AuditClient.AuditRecord::eventId)
                .collect(Collectors.toUnmodifiableSet());

        Map<String, GraphComparator.Metrics> metricsByStrategy = new LinkedHashMap<>();
        for (var entry : reconstructedByStrategy.entrySet()) {
            metricsByStrategy.put(entry.getKey(),
                    graphComparator.compare(groundTruth, entry.getValue(), transactionEventIds));
        }
        return new ScenarioResult(scenario.name(), metricsByStrategy);
    }

    private AggregateResult aggregate(String strategyName, List<ScenarioResult> perScenario) {
        int tp = 0;
        int fp = 0;
        int fn = 0;
        double coverageSum = 0;
        int n = 0;
        for (ScenarioResult result : perScenario) {
            GraphComparator.Metrics metrics = result.metricsByStrategy().get(strategyName);
            if (metrics == null) {
                continue;
            }
            tp += metrics.tp();
            fp += metrics.fp();
            fn += metrics.fn();
            coverageSum += metrics.coverage();
            n++;
        }

        double precision = (tp + fp) == 0 ? 1.0 : (double) tp / (tp + fp);
        double recall = (tp + fn) == 0 ? 1.0 : (double) tp / (tp + fn);
        double f1 = (precision + recall) == 0 ? 0.0 : 2 * precision * recall / (precision + recall);
        double coverage = n == 0 ? 0.0 : coverageSum / n;

        return new AggregateResult(strategyName, new GraphComparator.Metrics(coverage, precision, recall, f1, tp, fp, fn));
    }
}
