package com.sentinelops.notification;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class EscalationDtos {
    private EscalationDtos() {}
    public record StepRequest(@Min(0) @Max(604800) int delaySeconds,@NotNull UUID userId) {}
    public record PolicyRequest(@NotBlank @Size(max=120) String name,@Size(max=1000) String description,UUID serviceId,boolean defaultPolicy,boolean repeatEnabled,@Min(1) @Max(20) int maxAttempts,@NotEmpty @Size(max=20) List<@Valid StepRequest> steps) {}
    public record StepView(UUID id,int order,int delaySeconds,UUID userId,String userName,String userEmail) {}
    public record PolicyView(UUID id,UUID organizationId,String name,String description,UUID serviceId,boolean enabled,boolean defaultPolicy,boolean repeatEnabled,int maxAttempts,List<StepView> steps,Instant createdAt,Instant updatedAt) {}
    public record Page<T>(List<T> items,int page,int size,long totalElements,int totalPages) {}
    public record NotificationView(UUID id,UUID incidentId,String eventType,String title,String body,boolean read,Instant createdAt) {}
    public record PreferenceView(boolean inAppEnabled,boolean emailEnabled,boolean incidentTriggered,boolean assignmentChanged,boolean escalation,boolean incidentResolved,boolean incidentReopened,boolean comments,Instant updatedAt) {}
    public record PreferenceRequest(boolean inAppEnabled,boolean emailEnabled,boolean incidentTriggered,boolean assignmentChanged,boolean escalation,boolean incidentResolved,boolean incidentReopened,boolean comments) {}
}
