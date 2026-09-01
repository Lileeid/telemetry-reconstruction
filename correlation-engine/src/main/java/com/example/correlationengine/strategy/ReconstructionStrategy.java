package com.example.correlationengine.strategy;

import com.example.correlationengine.model.CausalGraph;
import com.example.correlationengine.model.ObservedEvent;

import java.util.List;

public interface ReconstructionStrategy {

    String name();

    CausalGraph reconstruct(List<ObservedEvent> events);
}
