package com.sentinelops.alert;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class AlertRuleDtos {
    private AlertRuleDtos() {}
    public enum ConditionType { ANY_MATCH, EVENT_COUNT_THRESHOLD, ERROR_RATE_THRESHOLD, CRITICAL_EVENT, REPEATED_FINGERPRINT }
    public enum EventType { ERROR, EXCEPTION, WARNING, LOG, CUSTOM }
    public enum EventSeverity { CRITICAL, HIGH, MEDIUM, LOW, INFO }
    public enum IncidentSeverity { CRITICAL, HIGH, MEDIUM, LOW }
    public record RuleRequest(@NotBlank @Size(max=120) String name, @Size(max=1000) String description,
                              @NotNull ConditionType conditionType, @Min(1) @Max(100000) int threshold,
                              @Min(10) @Max(86400) int windowSeconds, @Min(10) @Max(604800) int groupingWindowSeconds,
                              @Size(max=50) List<UUID> serviceIds, @Size(max=100) List<UUID> environmentIds,
                              @Size(max=5) List<EventType> eventTypes, @Size(max=5) List<EventSeverity> severities,
                              @NotNull IncidentSeverity incidentSeverity) {}
    public record RuleView(UUID id, UUID organizationId, String name, String description, boolean enabled,
                           ConditionType conditionType, int threshold, int windowSeconds, int groupingWindowSeconds,
                           List<UUID> serviceIds, List<UUID> environmentIds, List<EventType> eventTypes,
                           List<EventSeverity> severities, IncidentSeverity incidentSeverity,
                           UUID escalationPolicyId, UUID createdBy, UUID updatedBy, Instant createdAt, Instant updatedAt) {}
}
