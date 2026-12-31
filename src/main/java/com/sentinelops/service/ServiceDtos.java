package com.sentinelops.service;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ServiceDtos {
    private ServiceDtos() {}
    public enum ApplicationType { BACKEND, FRONTEND, MOBILE, WORKER, OTHER }
    public enum ServiceStatus { ACTIVE, PAUSED, ARCHIVED }
    public enum EnvironmentName { DEVELOPMENT, STAGING, PRODUCTION, CUSTOM }
    public enum EnvironmentStatus { ACTIVE, INACTIVE }
    public enum EventType { ERROR, EXCEPTION, WARNING, LOG, CUSTOM }
    public enum Severity { CRITICAL, HIGH, MEDIUM, LOW, INFO }
    public record CreateServiceRequest(@NotBlank @Size(max=120) String name, @Size(max=80) @Pattern(regexp="[a-z0-9]+(?:-[a-z0-9]+)*") String slug,
                                       @Size(max=1000) String description, @NotNull ApplicationType applicationType) {}
    public record UpdateServiceRequest(@NotBlank @Size(max=120) String name, @Size(max=80) @Pattern(regexp="[a-z0-9]+(?:-[a-z0-9]+)*") String slug,
                                       @Size(max=1000) String description, @NotNull ApplicationType applicationType) {}
    public record ServiceView(UUID id, UUID organizationId, String name, String slug, String description, ApplicationType applicationType,
                              ServiceStatus status, UUID createdBy, Instant createdAt, Instant updatedAt) {}
    public record EnvironmentRequest(@NotNull EnvironmentName name, @Size(max=80) @Pattern(regexp="[a-z0-9]+(?:-[a-z0-9]+)*") String slug,
                                     @Size(max=500) String description) {}
    public record EnvironmentUpdateRequest(@NotNull EnvironmentName name, @Size(max=80) @Pattern(regexp="[a-z0-9]+(?:-[a-z0-9]+)*") String slug,
                                           @Size(max=500) String description, @NotNull EnvironmentStatus status) {}
    public record EnvironmentView(UUID id, UUID organizationId, UUID serviceId, EnvironmentName name, String slug,
                                  String description, EnvironmentStatus status, Instant createdAt, Instant updatedAt) {}
    public record ApiKeyCreateRequest(@NotBlank @Size(max=120) String name, Instant expiresAt) {}
    public record ApiKeyView(UUID id, UUID serviceId, UUID environmentId, String name, String keyPrefix,
                             Instant createdAt, Instant lastUsedAt, Instant expiresAt, Instant revokedAt) {}
    public record ApiKeyCreated(ApiKeyView key, String rawKey) {}
    public record Page<T>(List<T> items, int page, int size, long totalElements, int totalPages) {}
    public record IngestRequest(@Size(max=200) String externalEventId, @NotNull EventType eventType, @NotNull Severity severity,
                                @NotBlank @Size(max=2000) String message, @NotBlank @Size(max=200) String source,
                                String environment, Instant timestamp, @Size(max=200) String fingerprint,
                                @Size(max=300) String exceptionName, @Size(max=48000) String stackTrace,
                                @Size(max=200) String requestId, @Size(max=200) String traceId,
                                @Size(max=255) String hostname, @Size(max=120) String applicationVersion,
                                List<@NotBlank @Size(max=100) String> tags, JsonNode metadata) {}
    public record IngestResult(UUID eventId, boolean duplicate, Instant receivedAt) {}
    public record EventView(UUID id, UUID organizationId, UUID serviceId, UUID environmentId, String environmentName,
                            EventType eventType, Severity severity, String message, String source, Instant timestamp,
                            Instant receivedAt, String fingerprint, String exceptionName, String stackTrace,
                            String requestId, String traceId, String hostname, String applicationVersion,
                            JsonNode tags, JsonNode metadata) {}
    public record EventSummary(UUID id, UUID serviceId, UUID environmentId, String environmentName, EventType eventType,
                               Severity severity, String message, String source, Instant timestamp, Instant receivedAt,
                               String fingerprint, String exceptionName, String requestId, String traceId,
                               String hostname, String applicationVersion, JsonNode tags) {}
}
