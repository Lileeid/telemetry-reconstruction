package com.example.correlationengine.strategy;

import com.example.correlationengine.collect.JaegerClient;
import com.example.correlationengine.model.CausalGraph;
import com.example.correlationengine.model.ObservedEvent;

import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Collectors;

public final class TraceReconstructionStrategy implements ReconstructionStrategy {

    private final JaegerClient jaegerClient;
    private final Function<ObservedEvent, String> groupingKey;
    private final BiFunction<String, Map<String, String>, Map<String, String>> topologyTransform;
    private final String name;

    public TraceReconstructionStrategy(JaegerClient jaegerClient, Function<ObservedEvent, String> groupingKey,
                                        BiFunction<String, Map<String, String>, Map<String, String>> topologyTransform,
                                        String name) {
        this.jaegerClient = jaegerClient;
        this.groupingKey = groupingKey;
        this.topologyTransform = topologyTransform;
        this.name = name;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public CausalGraph reconstruct(List<ObservedEvent> events) {
        CausalGraph graph = new CausalGraph();

        Map<String, List<ObservedEvent>> byGroup = events.stream()
                .collect(Collectors.groupingBy(groupingKey));

        for (List<ObservedEvent> groupEvents : byGroup.values()) {
            TraceAncestryReconstructor.reconstructGroup(groupEvents, jaegerClient, topologyTransform, graph);
        }

        return graph;
    }
}
