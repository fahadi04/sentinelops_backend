package com.sentinelops.notification;

import com.sentinelops.notification.EscalationDtos.*;
import com.sentinelops.security.OrganizationPermissions;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController @Validated @RequestMapping("/api/v1")
public class NotificationController {
    private final NotificationService notifications;private final OrganizationPermissions permissions;
    public NotificationController(NotificationService notifications,OrganizationPermissions permissions){this.notifications=notifications;this.permissions=permissions;}
    @GetMapping("/notifications") @PreAuthorize("@organizationPermissions.isMember(authentication)") Page<NotificationView> list(Authentication a,@RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="25") @Min(1) @Max(100) int size){return notifications.list(permissions.organizationId(a),permissions.userId(a),page,size);}
    @GetMapping("/notifications/unread-count") @PreAuthorize("@organizationPermissions.isMember(authentication)") long unread(Authentication a){return notifications.unread(permissions.organizationId(a),permissions.userId(a));}
    @PatchMapping("/notifications/{id}/read") @PreAuthorize("@organizationPermissions.isMember(authentication)") void read(@PathVariable UUID id,Authentication a){notifications.read(permissions.organizationId(a),permissions.userId(a),id);}
    @PatchMapping("/notifications/read-all") @PreAuthorize("@organizationPermissions.isMember(authentication)") void readAll(Authentication a){notifications.readAll(permissions.organizationId(a),permissions.userId(a));}
    @GetMapping("/notification-preferences") @PreAuthorize("@organizationPermissions.isMember(authentication)") PreferenceView preferences(Authentication a){return notifications.preferences(permissions.organizationId(a),permissions.userId(a));}
    @PatchMapping("/notification-preferences") @PreAuthorize("@organizationPermissions.isMember(authentication)") PreferenceView update(@Valid @RequestBody PreferenceRequest b,Authentication a){return notifications.updatePreferences(permissions.organizationId(a),permissions.userId(a),b);}
}
