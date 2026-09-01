package com.example.correlationengine.strategy;

import com.example.correlationengine.collect.JaegerClient;
import com.example.correlationengine.model.CausalGraph;
import com.example.correlationengine.model.ObservedEvent;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

final class TraceAncestryReconstructor {

    private TraceAncestryReconstructor() {
    }

    static void reconstructGroup(List<ObservedEvent> groupEvents, JaegerClient jaegerClient,
                                  BiFunction<String, Map<String, String>, Map<String, String>> topologyTransform,
                                  CausalGraph graph) {
        Map<String, ObservedEvent> eventBySpanId = new HashMap<>();
        for (ObservedEvent event : groupEvents) {
            if (event.spanId() != null) {
                eventBySpanId.put(event.spanId(), event);
            }
        }

        Map<String, Map<String, String>> topologyByTraceId = new HashMap<>();

        for (ObservedEvent event : groupEvents) {
            if (event.traceId() == null || event.spanId() == null) {
                graph.addRoot(event.eventId());
                continue;
            }

            Map<String, String> parentBySpanId = topologyByTraceId.computeIfAbsent(event.traceId(),
                    traceId -> topologyTransform.apply(traceId, jaegerClient.parentSpanIdsByTrace(traceId)));

            ObservedEvent predecessor = findNearestEventAncestor(event.spanId(), eventBySpanId, parentBySpanId);

            if (predecessor != null) {
                graph.addEdge(predecessor.eventId(), event.eventId());
            } else {
                graph.addRoot(event.eventId());
            }
        }
    }

    private static ObservedEvent findNearestEventAncestor(String spanId, Map<String, ObservedEvent> eventBySpanId,
                                                            Map<String, String> parentBySpanId) {
        String currentSpanId = parentBySpanId.get(spanId);
        int guard = 0;
        while (currentSpanId != null && guard++ < 100) {
            ObservedEvent candidate = eventBySpanId.get(currentSpanId);
            if (candidate != null) {
                return candidate;
            }
            currentSpanId = parentBySpanId.get(currentSpanId);
        }
        return null;
    }
}
