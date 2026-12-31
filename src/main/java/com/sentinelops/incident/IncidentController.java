package com.sentinelops.incident;

import com.sentinelops.incident.IncidentDtos.*;
import com.sentinelops.security.OrganizationPermissions;
import com.sentinelops.notification.EscalationEngine;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.UUID;

@RestController @Validated @RequestMapping("/api/v1/incidents")
public class IncidentController {
    private final IncidentService incidents; private final OrganizationPermissions permissions;private final EscalationEngine escalations;
    public IncidentController(IncidentService incidents,OrganizationPermissions permissions,EscalationEngine escalations){this.incidents=incidents;this.permissions=permissions;this.escalations=escalations;}
    @GetMapping @PreAuthorize("@organizationPermissions.isMember(authentication)")
    Page<IncidentView> list(Authentication a,@RequestParam(required=false) Status status,@RequestParam(required=false) Severity severity,@RequestParam(required=false) UUID serviceId,@RequestParam(required=false) UUID environmentId,@RequestParam(required=false) UUID assigneeId,@RequestParam(required=false) String search,@RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="25") @Min(1) @Max(100) int size,@RequestParam(defaultValue="lastSeen") String sort){return incidents.list(permissions.organizationId(a),status,severity,serviceId,environmentId,assigneeId,search,page,size,sort);}
    @GetMapping("/{id}") @PreAuthorize("@organizationPermissions.isMember(authentication)") IncidentView get(@PathVariable UUID id,Authentication a){return incidents.detail(permissions.organizationId(a),id);}
    @PostMapping("/{id}/acknowledge") @PreAuthorize("@organizationPermissions.canViewOperations(authentication)") IncidentView ack(@PathVariable UUID id,Authentication a){return incidents.transition(permissions.organizationId(a),permissions.userId(a),id,"acknowledge");}
    @PostMapping("/{id}/investigate") @PreAuthorize("@organizationPermissions.canViewOperations(authentication)") IncidentView investigate(@PathVariable UUID id,Authentication a){return incidents.transition(permissions.organizationId(a),permissions.userId(a),id,"investigate");}
    @PostMapping("/{id}/resolve") @PreAuthorize("@organizationPermissions.canViewOperations(authentication)") IncidentView resolve(@PathVariable UUID id,Authentication a){return incidents.transition(permissions.organizationId(a),permissions.userId(a),id,"resolve");}
    @PostMapping("/{id}/reopen") @PreAuthorize("@organizationPermissions.canViewOperations(authentication)") IncidentView reopen(@PathVariable UUID id,Authentication a){return incidents.transition(permissions.organizationId(a),permissions.userId(a),id,"reopen");}
    @PostMapping("/{id}/assign") @PreAuthorize("@organizationPermissions.canViewOperations(authentication)") IncidentView assign(@PathVariable UUID id,@Valid @RequestBody AssignRequest b,Authentication a){return incidents.assign(permissions.organizationId(a),permissions.userId(a),id,b.userId());}
    @DeleteMapping("/{id}/assignee") @PreAuthorize("@organizationPermissions.canViewOperations(authentication)") IncidentView unassign(@PathVariable UUID id,Authentication a){return incidents.unassign(permissions.organizationId(a),permissions.userId(a),id);}
    @GetMapping("/{id}/comments") @PreAuthorize("@organizationPermissions.canViewOperations(authentication)") List<CommentView> comments(@PathVariable UUID id,Authentication a){return incidents.comments(permissions.organizationId(a),id);}
    @PostMapping("/{id}/comments") @PreAuthorize("@organizationPermissions.canViewOperations(authentication)") ResponseEntity<CommentView> add(@PathVariable UUID id,@Valid @RequestBody CommentRequest b,Authentication a){return ResponseEntity.status(HttpStatus.CREATED).body(incidents.addComment(permissions.organizationId(a),permissions.userId(a),id,b.body()));}
    @PatchMapping("/{id}/comments/{commentId}") @PreAuthorize("@organizationPermissions.canViewOperations(authentication)") ResponseEntity<Void> edit(@PathVariable UUID id,@PathVariable UUID commentId,@Valid @RequestBody CommentRequest b,Authentication a){incidents.editComment(permissions.organizationId(a),permissions.userId(a),id,commentId,b.body());return ResponseEntity.noContent().build();}
    @DeleteMapping("/{id}/comments/{commentId}") @PreAuthorize("@organizationPermissions.canViewOperations(authentication)") ResponseEntity<Void> delete(@PathVariable UUID id,@PathVariable UUID commentId,Authentication a){incidents.deleteComment(permissions.organizationId(a),permissions.userId(a),id,commentId);return ResponseEntity.noContent().build();}
    @GetMapping("/{id}/timeline") @PreAuthorize("@organizationPermissions.isMember(authentication)") List<HistoryView> timeline(@PathVariable UUID id,Authentication a){return incidents.timeline(permissions.organizationId(a),id);}
    @GetMapping("/{id}/events") @PreAuthorize("@organizationPermissions.isMember(authentication)") List<EventView> events(@PathVariable UUID id,Authentication a){return incidents.events(permissions.organizationId(a),id);}
    @GetMapping("/{id}/escalations") @PreAuthorize("@organizationPermissions.isMember(authentication)") List<EscalationEngine.History> escalationHistory(@PathVariable UUID id,Authentication a){return escalations.history(permissions.organizationId(a),id);}
}
