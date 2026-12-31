package com.sentinelops.analytics;

import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.UUID;

public final class SlaDtos {
    private SlaDtos(){}
    public record PolicyRequest(@NotBlank @Size(max=120) String name,@Size(max=1000) String description,UUID serviceId,UUID environmentId,String severity,@Min(60) @Max(2592000) int responseTargetSeconds,@Min(60) @Max(7776000) int resolutionTargetSeconds,boolean enabled,Instant effectiveFrom,@NotBlank @Size(max=80) String timezone){}
    public record PolicyView(UUID id,UUID organizationId,String name,String description,UUID serviceId,String serviceName,UUID environmentId,String environmentName,String severity,int responseTargetSeconds,int resolutionTargetSeconds,boolean enabled,Instant effectiveFrom,String timezone,Instant createdAt,Instant updatedAt){}
    public record IncidentSla(UUID id,UUID incidentId,UUID policyId,String policyName,int responseTargetSeconds,int resolutionTargetSeconds,String responseStatus,String resolutionStatus,Instant responseBreachedAt,Instant resolutionBreachedAt,Instant updatedAt){}
    public record SlaHistory(UUID id,UUID incidentId,String dimension,String previousStatus,String newStatus,Instant occurredAt){}
}
