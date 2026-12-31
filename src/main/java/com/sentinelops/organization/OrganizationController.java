package com.sentinelops.organization;

import com.sentinelops.auth.AuthService;
import com.sentinelops.auth.AuthDtos;
import com.sentinelops.security.OrganizationPermissions;
import com.sentinelops.security.RequestOriginGuard;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@Validated
@RequestMapping("/api/v1")
public class OrganizationController {
    private final OrganizationService organizationService;
    private final AuthService authService;
    private final OrganizationPermissions permissions;
    private final RequestOriginGuard originGuard;
    private final String cookieName;
    private final String cookiePath;
    private final boolean cookieSecure;

    public OrganizationController(OrganizationService organizationService, AuthService authService,
                                  OrganizationPermissions permissions, RequestOriginGuard originGuard,
                                  @Value("${sentinelops.auth.refresh-cookie-name}") String cookieName,
                                  @Value("${sentinelops.auth.refresh-cookie-path}") String cookiePath,
                                  @Value("${sentinelops.auth.refresh-cookie-secure}") boolean cookieSecure) {
        this.organizationService = organizationService;
        this.authService = authService;
        this.permissions = permissions;
        this.originGuard = originGuard;
        this.cookieName = cookieName;
        this.cookiePath = cookiePath;
        this.cookieSecure = cookieSecure;
    }

    @GetMapping("/organizations")
    @PreAuthorize("@organizationPermissions.isActiveUser(authentication)")
    java.util.List<OrganizationDtos.OrganizationMembershipView> listOrganizations(Authentication authentication) {
        return organizationService.listForUser(permissions.userId(authentication));
    }

    @PostMapping("/organizations")
    @PreAuthorize("@organizationPermissions.isActiveUser(authentication)")
    ResponseEntity<OrganizationDtos.OrganizationView> createOrganization(@Valid @RequestBody OrganizationDtos.CreateRequest body,
                                                                         Authentication authentication) {
        return ResponseEntity.status(201).body(organizationService.create(permissions.userId(authentication), body.name()));
    }

    @GetMapping("/organizations/current")
    @PreAuthorize("@organizationPermissions.isMember(authentication)")
    OrganizationDtos.OrganizationView current(Authentication authentication) {
        return organizationService.current(permissions.userId(authentication), permissions.organizationId(authentication));
    }

    @PatchMapping("/organizations/current")
    @PreAuthorize("@organizationPermissions.canManageSettings(authentication)")
    OrganizationDtos.OrganizationView update(@Valid @RequestBody OrganizationDtos.UpdateRequest body, Authentication authentication) {
        return organizationService.update(permissions.organizationId(authentication), body.name());
    }

    @GetMapping("/organizations/current/members")
    @PreAuthorize("@organizationPermissions.isMember(authentication)")
    OrganizationDtos.MemberPage members(Authentication authentication,
                                        @RequestParam(defaultValue = "0") @Min(0) int page,
                                        @RequestParam(defaultValue = "25") @Min(1) @Max(100) int size) {
        return organizationService.members(permissions.organizationId(authentication), page, size);
    }

    @PatchMapping("/organizations/current/members/{userId}/role")
    @PreAuthorize("@organizationPermissions.canManageMembers(authentication)")
    OrganizationDtos.MemberView updateRole(@PathVariable UUID userId, @Valid @RequestBody OrganizationDtos.RoleUpdateRequest body,
                                           Authentication authentication) {
        return organizationService.updateRole(permissions.organizationId(authentication), userId, body.role());
    }

    @DeleteMapping("/organizations/current/members/{userId}")
    @PreAuthorize("@organizationPermissions.canManageMembers(authentication)")
    ResponseEntity<Void> removeMember(@PathVariable UUID userId, Authentication authentication) {
        organizationService.removeMember(permissions.organizationId(authentication), userId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/organizations/switch")
    @PreAuthorize("@organizationPermissions.isActiveUser(authentication)")
    OrganizationDtos.SwitchResponse switchOrganization(@Valid @RequestBody OrganizationDtos.SwitchRequest body,
            @CookieValue(name = "sentinelops_refresh", required = false) String refreshCookie,
            Authentication authentication, HttpServletRequest request) {
        originGuard.requireAllowed(request);
        AuthDtos.AccessTokenResponse token = authService.switchOrganization(permissions.userId(authentication), body.organizationId(), refreshCookie);
        return new OrganizationDtos.SwitchResponse(token.accessToken(), token.tokenType(), token.expiresIn(),
                new OrganizationDtos.AuthOrganization(token.activeOrganization().id(), token.activeOrganization().name(),
                        token.activeOrganization().slug(), token.activeOrganization().role()));
    }

    @PostMapping("/organizations/current/leave")
    @PreAuthorize("@organizationPermissions.isMember(authentication)")
    ResponseEntity<Void> leave(@CookieValue(name = "sentinelops_refresh", required = false) String refreshCookie,
                               Authentication authentication, HttpServletRequest request, HttpServletResponse response) {
        originGuard.requireAllowed(request);
        organizationService.leave(permissions.organizationId(authentication), permissions.userId(authentication));
        authService.logout(refreshCookie);
        clearCookie(response);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/organizations/current/invitations")
    @PreAuthorize("@organizationPermissions.canInvite(authentication)")
    ResponseEntity<OrganizationDtos.InvitationCreated> invite(@Valid @RequestBody OrganizationDtos.InviteRequest body,
                                                              Authentication authentication) {
        OrganizationDtos.InvitationCreated created = organizationService.invite(permissions.organizationId(authentication),
                permissions.userId(authentication), body.email(), body.role());
        return ResponseEntity.status(201).body(created);
    }

    @GetMapping("/organizations/current/invitations")
    @PreAuthorize("@organizationPermissions.canInvite(authentication)")
    OrganizationDtos.InvitationPage invitations(Authentication authentication,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "25") @Min(1) @Max(100) int size) {
        return organizationService.listInvitations(permissions.organizationId(authentication), page, size);
    }

    @DeleteMapping("/organizations/current/invitations/{invitationId}")
    @PreAuthorize("@organizationPermissions.canInvite(authentication)")
    ResponseEntity<Void> cancelInvitation(@PathVariable UUID invitationId, Authentication authentication) {
        organizationService.cancelInvitation(permissions.organizationId(authentication), invitationId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/invitations/accept")
    @PreAuthorize("@organizationPermissions.isActiveUser(authentication)")
    OrganizationDtos.AcceptedInvitation accept(@Valid @RequestBody OrganizationDtos.AcceptInvitationRequest body,
                                               Authentication authentication) {
        Jwt jwt = (Jwt) authentication.getPrincipal();
        return organizationService.acceptInvitation(UUID.fromString(jwt.getSubject()), jwt.getClaimAsString("email"), body.token());
    }

    private void clearCookie(HttpServletResponse response) {
        ResponseCookie cookie = ResponseCookie.from(cookieName, "").httpOnly(true).secure(cookieSecure)
                .sameSite("Strict").path(cookiePath).maxAge(0).build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }
}
