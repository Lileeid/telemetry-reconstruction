package com.example.correlationengine.groundtruth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;

public final class AuditClient {

    public record AuditRecord(String eventId, String eventType, String causationId) {
    }

    private final String gatewayBaseUrl;
    private final HttpClient httpClient = HttpClient.newHttpClient();
    private final ObjectMapper mapper = new ObjectMapper();

    public AuditClient(String gatewayBaseUrl) {
        this.gatewayBaseUrl = gatewayBaseUrl;
    }

    public List<AuditRecord> fetchByTransaction(String transactionId) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(gatewayBaseUrl + "/api/audit/events/by-transaction/" + transactionId))
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return List.of();
            }

            List<AuditRecord> records = new ArrayList<>();
            for (JsonNode node : mapper.readTree(response.body())) {
                records.add(new AuditRecord(
                        node.path("eventId").asText(null),
                        node.path("eventType").asText(null),
                        node.path("causationId").isNull() ? null : node.path("causationId").asText(null)
                ));
            }
            return records;
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return List.of();
        }
    }
}
