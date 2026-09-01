package com.example.correlationengine.strategy;

import com.example.correlationengine.model.ObservedEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.BiFunction;

public final class SpanLossSimulator {

    private SpanLossSimulator() {
    }

    public static BiFunction<String, Map<String, String>, Map<String, String>> randomLoss(double fraction, long seed) {
        return (traceId, topology) -> {
            if (fraction <= 0) {
                return topology;
            }
            Random random = new Random(seed ^ traceId.hashCode());
            Map<String, String> filtered = new HashMap<>();
            for (Map.Entry<String, String> entry : topology.entrySet()) {
                if (random.nextDouble() >= fraction) {
                    filtered.put(entry.getKey(), entry.getValue());
                }
            }
            return filtered;
        };
    }

    public static BiFunction<String, Map<String, String>, Map<String, String>> structuralLoss(
            String targetEventType, List<ObservedEvent> allEvents) {
        Set<String> droppedSpanIds = new HashSet<>();
        for (ObservedEvent event : allEvents) {
            if (targetEventType.equals(event.eventType()) && event.spanId() != null) {
                droppedSpanIds.add(event.spanId());
            }
        }
        return (traceId, topology) -> {
            Map<String, String> filtered = new HashMap<>(topology);
            filtered.keySet().removeAll(droppedSpanIds);
            return filtered;
        };
    }
}
