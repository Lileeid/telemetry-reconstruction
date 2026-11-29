package com.example.correlationengine.model;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

public final class CausalGraph {

    private final Map<String, String> predecessorByEventId = new HashMap<>();

    public void addRoot(String eventId) {
        predecessorByEventId.putIfAbsent(eventId, null);
    }

    public void addEdge(String predecessorEventId, String successorEventId) {
        predecessorByEventId.put(successorEventId, predecessorEventId);
    }

    public Optional<String> predecessorOf(String eventId) {
        return Optional.ofNullable(predecessorByEventId.get(eventId));
    }

    public boolean contains(String eventId) {
        return predecessorByEventId.containsKey(eventId);
    }

    public Map<String, String> asMap() {
        return Collections.unmodifiableMap(new HashMap<>(predecessorByEventId));
    }
}
