package com.example.correlationengine.strategy;

import com.example.correlationengine.model.CausalGraph;
import com.example.correlationengine.model.ObservedEvent;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TemporalBaselineStrategyTest {

    private final TemporalBaselineStrategy strategy = new TemporalBaselineStrategy();

    @Test
    void singleTransaction_reconstructsCorrectly() {
        List<ObservedEvent> events = List.of(
                event("a1", "OrderCreated", "txn-a", 0),
                event("a2", "PaymentCompleted", "txn-a", 1)
        );

        CausalGraph graph = strategy.reconstruct(events);

        assertThat(graph.predecessorOf("a2")).contains("a1");
    }

    @Test
    void concurrentTransactions_canMisattributeCauseAcrossTransactions() {
        List<ObservedEvent> events = List.of(
                event("a1", "OrderCreated", "txn-a", 0),
                event("b1", "OrderCreated", "txn-b", 1),
                event("a2", "PaymentCompleted", "txn-a", 2)
        );

        CausalGraph graph = strategy.reconstruct(events);

        assertThat(graph.predecessorOf("a2")).contains("b1");
    }

    private ObservedEvent event(String eventId, String eventType, String transactionId, long secondsOffset) {
        return new ObservedEvent(
                eventId, eventType, transactionId, "corr-" + transactionId, "some-service",
                Instant.EPOCH.plusSeconds(secondsOffset), "key-" + transactionId, "some.topic", null, null
        );
    }
}
