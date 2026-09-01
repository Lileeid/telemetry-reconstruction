package com.example.correlationengine.strategy;

import com.example.correlationengine.model.CausalGraph;
import com.example.correlationengine.model.ObservedEvent;

import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class TemporalBaselineStrategy implements ReconstructionStrategy {

    private static final Map<String, String> REQUIRED_PREDECESSOR_TYPE = Map.of(
            "PaymentCompleted", "OrderCreated",
            "PaymentFailed", "OrderCreated",
            "StockReserved", "PaymentCompleted",
            "StockFailed", "PaymentCompleted",
            "NotificationSent", "StockReserved"
    );

    @Override
    public String name() {
        return "S0-temporal-baseline";
    }

    @Override
    public CausalGraph reconstruct(List<ObservedEvent> events) {
        CausalGraph graph = new CausalGraph();
        Map<String, Deque<ObservedEvent>> unclaimedByType = new HashMap<>();

        List<ObservedEvent> byTime = events.stream()
                .sorted(Comparator.comparing(ObservedEvent::occurredAt))
                .toList();

        for (ObservedEvent event : byTime) {
            String requiredType = REQUIRED_PREDECESSOR_TYPE.get(event.eventType());
            if (requiredType == null) {
                graph.addRoot(event.eventId());
            } else {
                Deque<ObservedEvent> candidates = unclaimedByType.get(requiredType);
                ObservedEvent nearestCandidate = candidates == null ? null : candidates.pollLast();
                if (nearestCandidate != null) {
                    graph.addEdge(nearestCandidate.eventId(), event.eventId());
                } else {
                    graph.addRoot(event.eventId());
                }
            }

            unclaimedByType
                    .computeIfAbsent(event.eventType(), t -> new ArrayDeque<>())
                    .addLast(event);
        }

        return graph;
    }
}
