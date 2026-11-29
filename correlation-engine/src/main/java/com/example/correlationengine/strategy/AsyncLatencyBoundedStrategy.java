package com.example.correlationengine.strategy;

import com.example.correlationengine.model.CausalGraph;
import com.example.correlationengine.model.ObservedEvent;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** L2 (async variant): L1 plus an optional upper bound on predecessor-to-successor latency. */
public final class AsyncLatencyBoundedStrategy implements ReconstructionStrategy {

    private static final Map<String, String> REQUIRED_PREDECESSOR_TYPE = Map.of(
            "PaymentCompleted", "OrderCreated",
            "PaymentFailed", "OrderCreated",
            "StockReserved", "PaymentCompleted",
            "StockFailed", "PaymentCompleted",
            "NotificationSent", "StockReserved"
    );

    private final Duration maxLatency;

    public AsyncLatencyBoundedStrategy(Duration maxLatency) {
        this.maxLatency = maxLatency;
    }

    @Override
    public String name() {
        return "L2-async-latency-bounded";
    }

    @Override
    public CausalGraph reconstruct(List<ObservedEvent> events) {
        CausalGraph graph = new CausalGraph();

        Map<String, List<ObservedEvent>> byTransaction = events.stream()
                .collect(Collectors.groupingBy(ObservedEvent::transactionId));

        for (List<ObservedEvent> transactionEvents : byTransaction.values()) {
            reconstructGroup(transactionEvents, graph);
        }

        return graph;
    }

    private void reconstructGroup(List<ObservedEvent> groupEvents, CausalGraph graph) {
        for (ObservedEvent event : groupEvents) {
            String requiredType = REQUIRED_PREDECESSOR_TYPE.get(event.eventType());
            if (requiredType == null) {
                graph.addRoot(event.eventId());
                continue;
            }

            ObservedEvent predecessor = groupEvents.stream()
                    .filter(candidate -> candidate.eventType().equals(requiredType))
                    .filter(candidate -> candidate.occurredAt().compareTo(event.occurredAt()) <= 0)
                    .filter(candidate -> withinLatencyBound(candidate, event))
                    .max(Comparator.comparing(ObservedEvent::occurredAt))
                    .orElse(null);

            if (predecessor != null) {
                graph.addEdge(predecessor.eventId(), event.eventId());
            } else {
                graph.addRoot(event.eventId());
            }
        }
    }

    private boolean withinLatencyBound(ObservedEvent candidate, ObservedEvent event) {
        if (maxLatency == null) {
            return true;
        }
        Duration gap = Duration.between(candidate.occurredAt(), event.occurredAt());
        return gap.compareTo(maxLatency) <= 0;
    }
}
