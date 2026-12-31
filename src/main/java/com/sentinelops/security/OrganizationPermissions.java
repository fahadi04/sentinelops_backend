package com.sentinelops.security;

import com.sentinelops.organization.MembershipStatus;
import com.sentinelops.organization.OrganizationMembershipRepository;
import com.sentinelops.organization.OrganizationRole;
import com.sentinelops.user.AccountStatus;
import com.sentinelops.user.UserRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.UUID;

@Component("organizationPermissions")
public class OrganizationPermissions {
    private final OrganizationMembershipRepository memberships;
    private final UserRepository users;

    public OrganizationPermissions(OrganizationMembershipRepository memberships, UserRepository users) {
        this.memberships = memberships;
        this.users = users;
    }

    public boolean isMember(Authentication authentication) { return role(authentication) != null; }
    public boolean isActiveUser(Authentication authentication) {
        Jwt jwt = jwt(authentication);
        if (jwt == null) return false;
        try {
            return users.findById(UUID.fromString(jwt.getSubject()))
                    .map(user -> user.getStatus() == AccountStatus.ACTIVE).orElse(false);
        } catch (IllegalArgumentException exception) { return false; }
    }
    public boolean canManageSettings(Authentication authentication) { return hasRole(authentication, OrganizationRole.OWNER, OrganizationRole.ADMIN); }
    public boolean canManageMembers(Authentication authentication) { return hasRole(authentication, OrganizationRole.OWNER, OrganizationRole.ADMIN); }
    public boolean canInvite(Authentication authentication) { return hasRole(authentication, OrganizationRole.OWNER, OrganizationRole.ADMIN); }
    public boolean canViewOperations(Authentication authentication) {
        return hasRole(authentication, OrganizationRole.OWNER, OrganizationRole.ADMIN, OrganizationRole.RESPONDER);
    }
    public boolean isOwner(Authentication authentication) { return hasRole(authentication, OrganizationRole.OWNER); }

    public UUID userId(Authentication authentication) {
        Jwt jwt = jwt(authentication);
        return jwt == null ? null : UUID.fromString(jwt.getSubject());
    }

    public UUID organizationId(Authentication authentication) {
        Jwt jwt = jwt(authentication);
        return jwt == null ? null : UUID.fromString(jwt.getClaimAsString("org_id"));
    }

    public OrganizationRole role(Authentication authentication) {
        Jwt jwt = jwt(authentication);
        if (jwt == null) return null;
        try {
            UUID userId = UUID.fromString(jwt.getSubject());
            UUID organizationId = UUID.fromString(jwt.getClaimAsString("org_id"));
            if (!users.findById(userId).map(user -> user.getStatus() == AccountStatus.ACTIVE).orElse(false)) return null;
            return memberships.findByOrganizationIdAndUserIdAndStatus(organizationId, userId, MembershipStatus.ACTIVE)
                    .map(membership -> membership.getRole()).orElse(null);
        } catch (IllegalArgumentException exception) { return null; }
    }

    private boolean hasRole(Authentication authentication, OrganizationRole... allowed) {
        OrganizationRole current = role(authentication);
        return current != null && Arrays.asList(allowed).contains(current);
    }

    private Jwt jwt(Authentication authentication) {
        return authentication != null && authentication.getPrincipal() instanceof Jwt token ? token : null;
    }
}
