package com.sentinelops.alert;

import com.sentinelops.alert.AlertRuleDtos.RuleRequest;
import com.sentinelops.alert.AlertRuleDtos.RuleView;
import com.sentinelops.security.OrganizationPermissions;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/alert-rules")
public class AlertRuleController {
    private final AlertRuleService rules;private final OrganizationPermissions permissions;
    public AlertRuleController(AlertRuleService rules,OrganizationPermissions permissions){this.rules=rules;this.permissions=permissions;}
    @PostMapping @PreAuthorize("@organizationPermissions.canManageSettings(authentication)")
    ResponseEntity<RuleView> create(@Valid @RequestBody RuleRequest body,Authentication auth){return ResponseEntity.status(HttpStatus.CREATED).body(rules.create(permissions.organizationId(auth),permissions.userId(auth),body));}
    @GetMapping @PreAuthorize("@organizationPermissions.isMember(authentication)")
    List<RuleView> list(Authentication auth){return rules.list(permissions.organizationId(auth));}
    @GetMapping("/{ruleId}") @PreAuthorize("@organizationPermissions.isMember(authentication)")
    RuleView get(@PathVariable UUID ruleId,Authentication auth){return rules.get(permissions.organizationId(auth),ruleId);}
    @PatchMapping("/{ruleId}") @PreAuthorize("@organizationPermissions.canManageSettings(authentication)")
    RuleView update(@PathVariable UUID ruleId,@Valid @RequestBody RuleRequest body,Authentication auth){return rules.update(permissions.organizationId(auth),permissions.userId(auth),ruleId,body);}
    @PostMapping("/{ruleId}/enable") @PreAuthorize("@organizationPermissions.canManageSettings(authentication)")
    RuleView enable(@PathVariable UUID ruleId,Authentication auth){return rules.setEnabled(permissions.organizationId(auth),permissions.userId(auth),ruleId,true);}
    @PostMapping("/{ruleId}/disable") @PreAuthorize("@organizationPermissions.canManageSettings(authentication)")
    RuleView disable(@PathVariable UUID ruleId,Authentication auth){return rules.setEnabled(permissions.organizationId(auth),permissions.userId(auth),ruleId,false);}
    @DeleteMapping("/{ruleId}") @PreAuthorize("@organizationPermissions.canManageSettings(authentication)")
    ResponseEntity<Void> delete(@PathVariable UUID ruleId,Authentication auth){rules.delete(permissions.organizationId(auth),ruleId);return ResponseEntity.noContent().build();}
    @PatchMapping("/{ruleId}/escalation-policy") @PreAuthorize("@organizationPermissions.canManageSettings(authentication)")
    RuleView associatePolicy(@PathVariable UUID ruleId,@RequestBody java.util.Map<String,UUID> body,Authentication auth){return rules.associatePolicy(permissions.organizationId(auth),permissions.userId(auth),ruleId,body.get("policyId"));}
}
