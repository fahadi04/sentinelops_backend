package com.sentinelops.organization;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import com.sentinelops.user.AccountStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class OrganizationDtos {
    private OrganizationDtos() { }
    public record CreateRequest(@NotBlank @Size(max = 120) String name) { }
    public record UpdateRequest(@NotBlank @Size(max = 120) String name) { }
    public record OrganizationView(UUID id, String name, String slug, UUID ownerId,
                                   OrganizationStatus status, Instant createdAt, Instant updatedAt) { }
    public record OrganizationMembershipView(OrganizationView organization, OrganizationRole role,
                                             MembershipStatus membershipStatus, Instant joinedAt) { }
    public record MemberView(UUID userId, String name, String email, AccountStatus accountStatus,
                             OrganizationRole role, MembershipStatus status, Instant joinedAt) { }
    public record MemberPage(List<MemberView> items, int page, int size, long totalElements, int totalPages) { }
    public record SwitchRequest(@NotNull UUID organizationId) { }
    public record SwitchResponse(String accessToken, String tokenType, long expiresIn, AuthOrganization activeOrganization) { }
    public record AuthOrganization(UUID id, String name, String slug, OrganizationRole role) { }
    public record RoleUpdateRequest(@NotNull OrganizationRole role) { }
    public record InviteRequest(@NotBlank @Email @Size(max = 320) String email, @NotNull OrganizationRole role) { }
    public record InvitationView(UUID id, UUID organizationId, String email, OrganizationRole role,
                                 InvitationStatus status, UUID invitedBy, Instant createdAt, Instant expiresAt) { }
    public record InvitationPage(List<InvitationView> items, int page, int size, long totalElements, int totalPages) { }
    public record InvitationCreated(InvitationView invitation, String token) { }
    public record AcceptInvitationRequest(@NotBlank @Size(min = 40, max = 64) String token) { }
    public record AcceptedInvitation(UUID organizationId, String organizationName, OrganizationRole role) { }
}
