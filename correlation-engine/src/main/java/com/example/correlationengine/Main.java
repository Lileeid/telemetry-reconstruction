package com.example.correlationengine;

import com.example.correlationengine.collect.JaegerClient;
import com.example.correlationengine.collect.TelemetryCollector;
import com.example.correlationengine.eval.ExperimentRunner;
import com.example.correlationengine.groundtruth.AuditClient;
import com.example.correlationengine.model.ObservedEvent;
import com.example.correlationengine.report.ReportWriter;
import com.example.correlationengine.strategy.AsyncLatencyBoundedStrategy;
import com.example.correlationengine.strategy.GroupedTemporalStrategy;
import com.example.correlationengine.strategy.ReconstructionStrategy;
import com.example.correlationengine.strategy.SpanLossSimulator;
import com.example.correlationengine.strategy.TemporalBaselineStrategy;
import com.example.correlationengine.strategy.TraceReconstructionStrategy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiFunction;

public final class Main {

    private static final BiFunction<String, Map<String, String>, Map<String, String>> NO_LOSS = (traceId, topology) -> topology;

    public static void main(String[] args) throws IOException {
        if (args.length < 3) {
            System.err.println("Usage: correlation-engine <scenarios-file> <results-md-file> <raw-output-dir>");
            System.exit(1);
        }

        Path scenariosFile = Path.of(args[0]);
        Path resultsFile = Path.of(args[1]);
        Path rawDir = Path.of(args[2]);

        String kafkaBootstrapServers = env("KAFKA_BOOTSTRAP_SERVERS", "localhost:9092");
        String gatewayUrl = env("GATEWAY_URL", "http://localhost:8080");
        String jaegerUrl = env("JAEGER_URL", "http://localhost:16686");

        List<ExperimentRunner.Scenario> scenarios = readScenarios(scenariosFile);
        System.out.println("Loaded " + scenarios.size() + " scenario transaction(s) from " + scenariosFile);

        System.out.println("Collecting telemetry from Kafka (" + kafkaBootstrapServers + ")...");
        TelemetryCollector collector = new TelemetryCollector(kafkaBootstrapServers);
        List<ObservedEvent> events = collector.collect(Duration.ofSeconds(5), Duration.ofSeconds(60));
        System.out.println("Collected " + events.size() + " observed events (causationId never read).");

        JaegerClient jaegerClient = new JaegerClient(jaegerUrl);
        AuditClient auditClient = new AuditClient(gatewayUrl);
        ExperimentRunner runner = new ExperimentRunner(auditClient);

        List<ReconstructionStrategy> ladderStrategies = List.of(
                new TemporalBaselineStrategy(),
                new GroupedTemporalStrategy(),
                new AsyncLatencyBoundedStrategy(null),
                new TraceReconstructionStrategy(jaegerClient, ObservedEvent::transactionId, NO_LOSS, "L3-full-signal")
        );
        ExperimentRunner.ExperimentResult ladderResult = runner.run(events, ladderStrategies, scenarios);

        List<ExperimentRunner.Scenario> lossScenarios = scenarios.stream()
                .filter(s -> s.name().startsWith("success") || s.name().startsWith("concurrent-n10"))
                .toList();
        if (lossScenarios.isEmpty()) {
            lossScenarios = scenarios;
        }
        List<ReconstructionStrategy> lossStrategies = buildLossStrategies(jaegerClient, events);
        ExperimentRunner.ExperimentResult lossResult = runner.run(events, lossStrategies, lossScenarios);

        ReportWriter reportWriter = new ReportWriter();
        reportWriter.write(resultsFile, rawDir, ladderResult, lossResult);
        System.out.println("Wrote " + resultsFile + " and raw data under " + rawDir);

        for (ExperimentRunner.AggregateResult aggregate : ladderResult.aggregate()) {
            var m = aggregate.micro();
            System.out.printf(Locale.ROOT, "%-25s coverage=%.1f%% precision=%.1f%% recall=%.1f%% f1=%.1f%%%n",
                    aggregate.strategy(), m.coverage() * 100, m.precision() * 100, m.recall() * 100, m.f1() * 100);
        }
    }

    private static List<ReconstructionStrategy> buildLossStrategies(JaegerClient jaegerClient, List<ObservedEvent> events) {
        List<ReconstructionStrategy> strategies = new ArrayList<>();
        strategies.add(new TraceReconstructionStrategy(jaegerClient, ObservedEvent::transactionId, NO_LOSS, "loss-random-0pct"));
        for (int pct : List.of(5, 10, 20, 30)) {
            strategies.add(new TraceReconstructionStrategy(jaegerClient, ObservedEvent::transactionId,
                    SpanLossSimulator.randomLoss(pct / 100.0, 42L), "loss-random-" + pct + "pct"));
        }
        for (String eventType : List.of("PaymentCompleted", "StockReserved")) {
            strategies.add(new TraceReconstructionStrategy(jaegerClient, ObservedEvent::transactionId,
                    SpanLossSimulator.structuralLoss(eventType, events), "loss-structural-" + eventType));
        }
        return strategies;
    }

    private static List<ExperimentRunner.Scenario> readScenarios(Path file) throws IOException {
        List<ExperimentRunner.Scenario> scenarios = new ArrayList<>();
        for (String line : Files.readAllLines(file)) {
            String trimmed = line.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            int separator = trimmed.indexOf(':');
            if (separator < 0) {
                continue;
            }
            scenarios.add(new ExperimentRunner.Scenario(
                    trimmed.substring(0, separator).strip(),
                    trimmed.substring(separator + 1).strip()
            ));
        }
        return scenarios;
    }

    private static String env(String key, String defaultValue) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? defaultValue : value;
    }
}
