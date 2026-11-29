package com.example.correlationengine.strategy;

import com.example.correlationengine.model.CausalGraph;
import com.example.correlationengine.model.ObservedEvent;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AsyncLatencyBoundedStrategyTest {

    private final GroupedTemporalStrategy l1 = new GroupedTemporalStrategy();

    @Test
    void withoutQuantile_matchesL1Exactly() {
        AsyncLatencyBoundedStrategy strategy = new AsyncLatencyBoundedStrategy(null);
        List<ObservedEvent> events = List.of(
                event("a1", "OrderCreated", "txn-a", 0),
                event("a2", "PaymentCompleted", "txn-a", 1),
                event("a3", "PaymentCompleted", "txn-a", 2)
        );

        CausalGraph l2Graph = strategy.reconstruct(events);
        CausalGraph l1Graph = l1.reconstruct(events);

        assertThat(l2Graph.asMap()).isEqualTo(l1Graph.asMap());
    }

    @Test
    void quantileRejectsAnImplausiblyDistantCandidate() {
        List<ObservedEvent> events = List.of(
                event("a1", "OrderCreated", "txn-a", 0),
                event("a2", "PaymentCompleted", "txn-a", 1000)
        );

        AsyncLatencyBoundedStrategy tight = new AsyncLatencyBoundedStrategy(Duration.ofSeconds(10));
        AsyncLatencyBoundedStrategy loose = new AsyncLatencyBoundedStrategy(Duration.ofSeconds(10_000));

        assertThat(tight.reconstruct(events).predecessorOf("a2")).isEmpty();
        assertThat(loose.reconstruct(events).predecessorOf("a2")).contains("a1");
    }

    @Test
    void quantileRejectionIsMonotonicInTimeGap() {
        List<ObservedEvent> events = List.of(
                event("pay", "PaymentCompleted", "txn-a", 0),
                event("stock-nearer", "StockReserved", "txn-a", 90),
                event("stock-farther", "StockReserved", "txn-a", 1),
                event("notif", "NotificationSent", "txn-a", 101)
        );

        AsyncLatencyBoundedStrategy strategy = new AsyncLatencyBoundedStrategy(Duration.ofSeconds(5));

        assertThat(strategy.reconstruct(events).predecessorOf("notif")).isEmpty();
    }

    @Test
    void tieBreak_matchesL1OnExactTimestampTie() {
        long tieTime = 5;
        List<ObservedEvent> events = List.of(
                event("pay", "PaymentCompleted", "txn-a", 0),
                event("stock-first", "StockReserved", "txn-a", tieTime),
                event("stock-second", "StockReserved", "txn-a", tieTime),
                event("notif", "NotificationSent", "txn-a", tieTime)
        );

        AsyncLatencyBoundedStrategy strategy = new AsyncLatencyBoundedStrategy(null);

        assertThat(strategy.reconstruct(events).predecessorOf("notif")).contains("stock-first");
    }

    private ObservedEvent event(String eventId, String eventType, String transactionId, long secondsOffset) {
        return new ObservedEvent(
                eventId, eventType, transactionId, "corr-" + transactionId, "some-service",
                Instant.EPOCH.plusSeconds(secondsOffset), "key-" + transactionId, "some.topic", null, null
        );
    }
}
