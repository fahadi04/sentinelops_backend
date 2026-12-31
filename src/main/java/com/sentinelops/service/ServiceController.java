package com.sentinelops.service;

import com.sentinelops.service.ServiceDtos.*;
import com.sentinelops.security.OrganizationPermissions;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.CacheControl;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.UUID;

@RestController
@Validated
@RequestMapping("/api/v1")
public class ServiceController {
    private final ServiceManagementService services;
    private final OrganizationPermissions permissions;
    public ServiceController(ServiceManagementService services, OrganizationPermissions permissions) { this.services=services; this.permissions=permissions; }

    @PostMapping("/services") @PreAuthorize("@organizationPermissions.canManageSettings(authentication)")
    ResponseEntity<ServiceView> create(@Valid @RequestBody CreateServiceRequest body, Authentication auth) { return ResponseEntity.status(HttpStatus.CREATED).body(services.createService(permissions.organizationId(auth),permissions.userId(auth),body)); }
    @GetMapping("/services") @PreAuthorize("@organizationPermissions.isMember(authentication)")
    Page<ServiceView> list(Authentication auth,@RequestParam(required=false) String search,@RequestParam(required=false) ServiceStatus status,@RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="25") @Min(1) @Max(100) int size,@RequestParam(defaultValue="name") String sort) { return services.listServices(permissions.organizationId(auth),search,status,page,size,sort); }
    @GetMapping("/services/{serviceId}") @PreAuthorize("@organizationPermissions.isMember(authentication)")
    ServiceView get(@PathVariable UUID serviceId,Authentication auth) { return services.getService(permissions.organizationId(auth),serviceId); }
    @PatchMapping("/services/{serviceId}") @PreAuthorize("@organizationPermissions.canManageSettings(authentication)")
    ServiceView update(@PathVariable UUID serviceId,@Valid @RequestBody UpdateServiceRequest body,Authentication auth) { return services.updateService(permissions.organizationId(auth),serviceId,body); }
    @PostMapping("/services/{serviceId}/pause") @PreAuthorize("@organizationPermissions.canManageSettings(authentication)")
    ServiceView pause(@PathVariable UUID serviceId,Authentication auth) { return services.changeServiceStatus(permissions.organizationId(auth),serviceId,ServiceStatus.PAUSED); }
    @PostMapping("/services/{serviceId}/resume") @PreAuthorize("@organizationPermissions.canManageSettings(authentication)")
    ServiceView resume(@PathVariable UUID serviceId,Authentication auth) { return services.changeServiceStatus(permissions.organizationId(auth),serviceId,ServiceStatus.ACTIVE); }
    @PostMapping("/services/{serviceId}/archive") @PreAuthorize("@organizationPermissions.canManageSettings(authentication)")
    ServiceView archive(@PathVariable UUID serviceId,Authentication auth) { return services.changeServiceStatus(permissions.organizationId(auth),serviceId,ServiceStatus.ARCHIVED); }

    @PostMapping("/services/{serviceId}/environments") @PreAuthorize("@organizationPermissions.canManageSettings(authentication)")
    ResponseEntity<EnvironmentView> createEnvironment(@PathVariable UUID serviceId,@Valid @RequestBody EnvironmentRequest body,Authentication auth) { return ResponseEntity.status(HttpStatus.CREATED).body(services.createEnvironment(permissions.organizationId(auth),serviceId,body)); }
    @GetMapping("/services/{serviceId}/environments") @PreAuthorize("@organizationPermissions.isMember(authentication)")
    java.util.List<EnvironmentView> environments(@PathVariable UUID serviceId,Authentication auth) { return services.listEnvironments(permissions.organizationId(auth),serviceId); }
    @PatchMapping("/services/{serviceId}/environments/{environmentId}") @PreAuthorize("@organizationPermissions.canManageSettings(authentication)")
    EnvironmentView updateEnvironment(@PathVariable UUID serviceId,@PathVariable UUID environmentId,@Valid @RequestBody EnvironmentUpdateRequest body,Authentication auth) { return services.updateEnvironment(permissions.organizationId(auth),serviceId,environmentId,body); }
    @DeleteMapping("/services/{serviceId}/environments/{environmentId}") @PreAuthorize("@organizationPermissions.canManageSettings(authentication)")
    ResponseEntity<Void> deleteEnvironment(@PathVariable UUID serviceId,@PathVariable UUID environmentId,Authentication auth) { services.deleteEnvironment(permissions.organizationId(auth),serviceId,environmentId); return ResponseEntity.noContent().build(); }

    @PostMapping("/services/{serviceId}/environments/{environmentId}/api-keys") @PreAuthorize("@organizationPermissions.canManageSettings(authentication)")
    ResponseEntity<ApiKeyCreated> createKey(@PathVariable UUID serviceId,@PathVariable UUID environmentId,@Valid @RequestBody ApiKeyCreateRequest body,Authentication auth) { return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(services.createKey(permissions.organizationId(auth),permissions.userId(auth),serviceId,environmentId,body)); }
    @GetMapping("/services/{serviceId}/environments/{environmentId}/api-keys") @PreAuthorize("@organizationPermissions.canManageSettings(authentication)")
    java.util.List<ApiKeyView> keys(@PathVariable UUID serviceId,@PathVariable UUID environmentId,Authentication auth) { return services.listKeys(permissions.organizationId(auth),serviceId,environmentId); }
    @DeleteMapping("/api-keys/{keyId}") @PreAuthorize("@organizationPermissions.canManageSettings(authentication)")
    ResponseEntity<Void> revokeKey(@PathVariable UUID keyId,Authentication auth) { services.revokeKey(permissions.organizationId(auth),keyId); return ResponseEntity.noContent().build(); }
    @PostMapping("/api-keys/{keyId}/rotate") @PreAuthorize("@organizationPermissions.canManageSettings(authentication)")
    ResponseEntity<ApiKeyCreated> rotateKey(@PathVariable UUID keyId,Authentication auth) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(services.rotateKey(permissions.organizationId(auth),permissions.userId(auth),keyId)); }

    @PostMapping("/events/ingest")
    ResponseEntity<IngestResult> ingest(@RequestHeader(name="X-SentinelOps-Key",required=false) String key,@Valid @RequestBody IngestRequest body) { return ResponseEntity.status(HttpStatus.ACCEPTED).body(services.ingest(key,body)); }
    @GetMapping("/events") @PreAuthorize("@organizationPermissions.isMember(authentication)")
    Page<EventSummary> events(Authentication auth,@RequestParam(required=false) UUID serviceId,@RequestParam(required=false) UUID environmentId,@RequestParam(required=false) Severity severity,@RequestParam(required=false) EventType eventType,@RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant from,@RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant to,@RequestParam(required=false) String search,@RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="25") @Min(1) @Max(100) int size) { return services.listEvents(permissions.organizationId(auth),serviceId,environmentId,severity,eventType,from,to,search,page,size); }
    @GetMapping("/services/{serviceId}/events") @PreAuthorize("@organizationPermissions.isMember(authentication)")
    Page<EventSummary> serviceEvents(Authentication auth,@PathVariable UUID serviceId,@RequestParam(required=false) UUID environmentId,@RequestParam(required=false) Severity severity,@RequestParam(required=false) EventType eventType,@RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant from,@RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant to,@RequestParam(required=false) String search,@RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="25") @Min(1) @Max(100) int size) { return services.listEvents(permissions.organizationId(auth),serviceId,environmentId,severity,eventType,from,to,search,page,size); }
    @GetMapping("/events/{eventId}") @PreAuthorize("@organizationPermissions.isMember(authentication)")
    EventView event(@PathVariable UUID eventId,Authentication auth) { return services.getEvent(permissions.organizationId(auth),eventId); }
}
