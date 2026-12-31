package com.sentinelops.notification;

import com.sentinelops.notification.EscalationDtos.*;
import com.sentinelops.security.OrganizationPermissions;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.UUID;

@RestController @RequestMapping("/api/v1/escalation-policies")
public class EscalationPolicyController {
    private final EscalationPolicyService policies;private final OrganizationPermissions permissions;
    public EscalationPolicyController(EscalationPolicyService policies,OrganizationPermissions permissions){this.policies=policies;this.permissions=permissions;}
    @PostMapping @PreAuthorize("@organizationPermissions.canManageSettings(authentication)") ResponseEntity<PolicyView> create(@Valid @RequestBody PolicyRequest b,Authentication a){return ResponseEntity.status(HttpStatus.CREATED).body(policies.create(permissions.organizationId(a),permissions.userId(a),b));}
    @GetMapping @PreAuthorize("@organizationPermissions.isMember(authentication)") List<PolicyView> list(Authentication a){return policies.list(permissions.organizationId(a));}
    @GetMapping("/{id}") @PreAuthorize("@organizationPermissions.isMember(authentication)") PolicyView get(@PathVariable UUID id,Authentication a){return policies.get(permissions.organizationId(a),id);}
    @PatchMapping("/{id}") @PreAuthorize("@organizationPermissions.canManageSettings(authentication)") PolicyView update(@PathVariable UUID id,@Valid @RequestBody PolicyRequest b,Authentication a){return policies.update(permissions.organizationId(a),permissions.userId(a),id,b);}
    @PostMapping("/{id}/enable") @PreAuthorize("@organizationPermissions.canManageSettings(authentication)") PolicyView enable(@PathVariable UUID id,Authentication a){return policies.enable(permissions.organizationId(a),id,true);}
    @PostMapping("/{id}/disable") @PreAuthorize("@organizationPermissions.canManageSettings(authentication)") PolicyView disable(@PathVariable UUID id,Authentication a){return policies.enable(permissions.organizationId(a),id,false);}
    @DeleteMapping("/{id}") @PreAuthorize("@organizationPermissions.canManageSettings(authentication)") ResponseEntity<Void> delete(@PathVariable UUID id,Authentication a){policies.delete(permissions.organizationId(a),id);return ResponseEntity.noContent().build();}
}
