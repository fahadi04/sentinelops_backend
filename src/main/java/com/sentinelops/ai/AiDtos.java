package com.sentinelops.ai;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class AiDtos {
    private AiDtos() {}
    public record AnalysisView(UUID id, UUID incidentId, String provider, String model, String status,
                               int analysisVersion, String promptVersion, JsonNode result, String errorCode,
                               Integer inputTokens, Integer outputTokens, Long processingDurationMs,
                               Instant createdAt, Instant completedAt) {}
    public record ChatRequest(@NotBlank @Size(max=2000) String message) {}
    public record ChatMessage(UUID id, String role, String body, List<String> evidenceRefs, Instant createdAt) {}
    public record SimilarIncident(UUID id, long incidentNumber, String title, String status, String severity,
                                  String serviceName, String environmentName, Instant lastSeen,
                                  Instant resolvedAt, String similarity, List<String> reasons,
                                  List<String> previousResolutionNotes) {}
    public record UsageView(long totalRequests, long successfulRequests, long failedRequests,
                            long inputTokens, long outputTokens, long totalTokens,
                            long maxRequestsPerDay, long requestsToday, String estimatedCost,
                            int maxConcurrentJobs, int maxContextCharacters) {}
}
