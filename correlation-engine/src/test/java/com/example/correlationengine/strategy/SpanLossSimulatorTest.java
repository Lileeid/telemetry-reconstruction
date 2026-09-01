package com.example.correlationengine.strategy;

import com.example.correlationengine.model.ObservedEvent;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

import static org.assertj.core.api.Assertions.assertThat;

class SpanLossSimulatorTest {

    @Test
    void randomLoss_zeroFraction_keepsEverything() {
        BiFunction<String, Map<String, String>, Map<String, String>> transform = SpanLossSimulator.randomLoss(0.0, 1L);
        Map<String, String> topology = Map.of("span-1", "parent-1", "span-2", "parent-2");

        assertThat(transform.apply("trace-1", topology)).isEqualTo(topology);
    }

    @Test
    void randomLoss_fullFraction_dropsEverything() {
        BiFunction<String, Map<String, String>, Map<String, String>> transform = SpanLossSimulator.randomLoss(1.0, 1L);
        Map<String, String> topology = Map.of("span-1", "parent-1", "span-2", "parent-2");

        assertThat(transform.apply("trace-1", topology)).isEmpty();
    }

    @Test
    void randomLoss_isDeterministicForTheSameTrace() {
        BiFunction<String, Map<String, String>, Map<String, String>> transform = SpanLossSimulator.randomLoss(0.5, 42L);
        Map<String, String> topology = Map.of("span-1", "p1", "span-2", "p2", "span-3", "p3", "span-4", "p4");

        Map<String, String> first = transform.apply("trace-1", topology);
        Map<String, String> second = transform.apply("trace-1", topology);

        assertThat(first).isEqualTo(second);
    }

    @Test
    void structuralLoss_dropsOnlyTheTargetedEventTypeSpans() {
        List<ObservedEvent> events = List.of(
                event("e1", "OrderCreated", "span-order"),
                event("e2", "PaymentCompleted", "span-payment"),
                event("e3", "StockReserved", "span-stock")
        );
        BiFunction<String, Map<String, String>, Map<String, String>> transform =
                SpanLossSimulator.structuralLoss("PaymentCompleted", events);

        Map<String, String> topology = Map.of(
                "span-order", "root",
                "span-payment", "span-order",
                "span-stock", "span-payment"
        );

        Map<String, String> filtered = transform.apply("trace-1", topology);

        assertThat(filtered).containsOnlyKeys("span-order", "span-stock");
    }

    private ObservedEvent event(String eventId, String eventType, String spanId) {
        return new ObservedEvent(
                eventId, eventType, "txn-1", "corr-1", "some-service",
                Instant.EPOCH, "key-1", "some.topic", "trace-1", spanId
        );
    }
}
