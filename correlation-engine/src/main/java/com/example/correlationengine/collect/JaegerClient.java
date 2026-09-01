package com.example.correlationengine.collect;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.Map;

public final class JaegerClient {

    private final String baseUrl;
    private final HttpClient httpClient = HttpClient.newHttpClient();
    private final ObjectMapper mapper = new ObjectMapper();
    private final Map<String, Map<String, String>> parentBySpanIdCache = new HashMap<>();

    public JaegerClient(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public Map<String, String> parentSpanIdsByTrace(String traceId) {
        return parentBySpanIdCache.computeIfAbsent(traceId, this::fetchParentSpanIds);
    }

    private Map<String, String> fetchParentSpanIds(String traceId) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/api/traces/" + traceId))
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return Map.of();
            }

            JsonNode root = mapper.readTree(response.body());
            JsonNode traces = root.path("data");
            if (!traces.isArray() || traces.isEmpty()) {
                return Map.of();
            }

            Map<String, String> parentBySpanId = new HashMap<>();
            for (JsonNode span : traces.get(0).path("spans")) {
                String spanId = span.path("spanID").asText(null);
                if (spanId == null) {
                    continue;
                }
                JsonNode references = span.path("references");
                for (JsonNode reference : references) {
                    if ("CHILD_OF".equals(reference.path("refType").asText())) {
                        parentBySpanId.put(spanId, reference.path("spanID").asText(null));
                        break;
                    }
                }
            }
            return parentBySpanId;
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return Map.of();
        }
    }
}
