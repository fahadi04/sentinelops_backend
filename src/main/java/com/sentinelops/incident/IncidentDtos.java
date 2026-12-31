package com.sentinelops.incident;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class IncidentDtos {
    private IncidentDtos() {}
    public enum Status { TRIGGERED, ACKNOWLEDGED, INVESTIGATING, RESOLVED, REOPENED }
    public enum Severity { CRITICAL, HIGH, MEDIUM, LOW }
    public record IncidentView(UUID id, UUID organizationId, long incidentNumber, String reference, String title,
                               String description, UUID serviceId, String serviceName, UUID environmentId,
                               String environmentName, UUID alertRuleId, String fingerprint, Severity severity,
                               Status status, int occurrenceCount, Instant firstSeen, Instant lastSeen,
                               Instant acknowledgedAt, Instant resolvedAt, UUID assigneeId, String assigneeName,
                               Instant createdAt, Instant updatedAt) {}
    public record Page<T>(List<T> items,int page,int size,long totalElements,int totalPages) {}
    public record AssignRequest(@NotNull UUID userId) {}
    public record CommentRequest(@NotBlank @Size(max=5000) String body) {}
    public record CommentView(UUID id,UUID incidentId,UUID authorId,String authorName,String body,Instant createdAt,Instant updatedAt) {}
    public record HistoryView(UUID id,UUID incidentId,UUID actorId,String actorName,String actionType,String previousValue,
                              String newValue,com.fasterxml.jackson.databind.JsonNode metadata,Instant createdAt) {}
    public record EventView(UUID id,String eventType,String severity,String message,String source,String exceptionName,
                            String stackTrace,String requestId,String traceId,Instant timestamp,Instant receivedAt) {}
}
