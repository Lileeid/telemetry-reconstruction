package com.example.correlationengine.groundtruth;

import com.example.correlationengine.model.CausalGraph;

import java.util.List;

public final class GroundTruthGraphBuilder {

    public CausalGraph build(List<AuditClient.AuditRecord> auditRecords) {
        CausalGraph graph = new CausalGraph();
        for (AuditClient.AuditRecord record : auditRecords) {
            if (record.causationId() == null) {
                graph.addRoot(record.eventId());
            } else {
                graph.addEdge(record.causationId(), record.eventId());
            }
        }
        return graph;
    }
}
