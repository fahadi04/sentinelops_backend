package com.sentinelops.organization;

import com.sentinelops.auth.AuthService;
import com.sentinelops.auth.TokenHashing;
import com.sentinelops.common.ApiException;
import com.sentinelops.user.UserAccount;
import com.sentinelops.user.UserRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

@Service
public class OrganizationService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final OrganizationRepository organizations;
    private final OrganizationMembershipRepository memberships;
    private final OrganizationInvitationRepository invitations;
    private final UserRepository users;

    public OrganizationService(OrganizationRepository organizations, OrganizationMembershipRepository memberships,
                               OrganizationInvitationRepository invitations, UserRepository users) {
        this.organizations = organizations;
        this.memberships = memberships;
        this.invitations = invitations;
        this.users = users;
    }

    @Transactional
    public OrganizationDtos.OrganizationView create(UUID userId, String name) {
        Instant now = Instant.now();
        Organization organization = organizations.saveAndFlush(new Organization(name.trim(), uniqueSlug(name), userId, now));
        memberships.save(new OrganizationMembership(organization.getId(), userId, OrganizationRole.OWNER, now));
        return view(organization);
    }

    @Transactional(readOnly = true)
    public OrganizationDtos.OrganizationView current(UUID userId, UUID organizationId) {
        requireMember(userId, organizationId);
        return view(requireOrganization(organizationId));
    }

    @Transactional(readOnly = true)
    public List<OrganizationDtos.OrganizationMembershipView> listForUser(UUID userId) {
        return memberships.findByUserIdAndStatusOrderByCreatedAtAsc(userId, MembershipStatus.ACTIVE).stream()
                .map(membership -> new OrganizationDtos.OrganizationMembershipView(
                        view(requireOrganization(membership.getOrganizationId())), membership.getRole(), membership.getStatus(), membership.getCreatedAt()))
                .toList();
    }

    @Transactional
    public OrganizationDtos.OrganizationView update(UUID organizationId, String name) {
        Organization organization = requireOrganization(organizationId);
        organization.updateName(name.trim(), Instant.now());
        return view(organizations.save(organization));
    }

    @Transactional(readOnly = true)
    public OrganizationDtos.MemberPage members(UUID organizationId, int page, int size) {
        Page<OrganizationMembership> result = memberships.findByOrganizationIdAndStatus(organizationId,
                MembershipStatus.ACTIVE, PageRequest.of(page, size, Sort.by("createdAt").ascending()));
        List<OrganizationDtos.MemberView> items = result.getContent().stream().map(membership -> {
            UserAccount user = users.findById(membership.getUserId()).orElseThrow();
            return new OrganizationDtos.MemberView(user.getId(), user.getName(), user.getEmail(), user.getStatus(),
                    membership.getRole(), membership.getStatus(), membership.getCreatedAt());
        }).toList();
        return new OrganizationDtos.MemberPage(items, page, size, result.getTotalElements(), result.getTotalPages());
    }

    @Transactional
    public OrganizationDtos.MemberView updateRole(UUID organizationId, UUID targetUserId, OrganizationRole role) {
        if (role == OrganizationRole.OWNER) throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_ROLE", "Ownership transfer is not available");
        Organization organization = requireOrganization(organizationId);
        OrganizationMembership membership = requireMember(targetUserId, organizationId);
        if (organization.getOwnerId().equals(targetUserId) || membership.getRole() == OrganizationRole.OWNER) {
            throw new ApiException(HttpStatus.CONFLICT, "OWNER_PROTECTED", "The organization owner cannot be demoted");
        }
        membership.changeRole(role);
        UserAccount user = users.findById(targetUserId).orElseThrow();
        return new OrganizationDtos.MemberView(user.getId(), user.getName(), user.getEmail(), user.getStatus(),
                role, membership.getStatus(), membership.getCreatedAt());
    }

    @Transactional
    public void removeMember(UUID organizationId, UUID targetUserId) {
        Organization organization = requireOrganization(organizationId);
        OrganizationMembership membership = requireMember(targetUserId, organizationId);
        if (organization.getOwnerId().equals(targetUserId) || membership.getRole() == OrganizationRole.OWNER) {
            throw new ApiException(HttpStatus.CONFLICT, "OWNER_PROTECTED", "The organization owner cannot be removed");
        }
        membership.leave();
    }

    @Transactional
    public void leave(UUID organizationId, UUID userId) {
        Organization organization = requireOrganization(organizationId);
        OrganizationMembership membership = requireMember(userId, organizationId);
        if (organization.getOwnerId().equals(userId) || membership.getRole() == OrganizationRole.OWNER) {
            throw new ApiException(HttpStatus.CONFLICT, "OWNER_CANNOT_LEAVE", "Transfer ownership before leaving this organization");
        }
        membership.leave();
    }

    @Transactional
    public OrganizationDtos.InvitationCreated invite(UUID organizationId, UUID inviterId, String email, OrganizationRole role) {
        if (role == OrganizationRole.OWNER) throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_INVITATION_ROLE", "Invitations cannot assign the OWNER role");
        String normalizedEmail = AuthService.normalizeEmail(email);
        UserAccount existing = users.findByEmail(normalizedEmail).orElse(null);
        if (existing != null && memberships.existsByOrganizationIdAndUserIdAndStatus(organizationId, existing.getId(), MembershipStatus.ACTIVE)) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_A_MEMBER", "This user is already an organization member");
        }
        OrganizationInvitation previous = invitations.findByOrganizationIdAndEmailAndStatus(organizationId, normalizedEmail, InvitationStatus.PENDING).orElse(null);
        Instant now = Instant.now();
        if (previous != null && previous.getExpiresAt().isAfter(now)) {
            throw new ApiException(HttpStatus.CONFLICT, "INVITATION_ALREADY_PENDING", "An active invitation already exists for this email");
        }
        if (previous != null) { previous.expire(); invitations.save(previous); }
        String token = randomToken();
        OrganizationInvitation invite = invitations.saveAndFlush(new OrganizationInvitation(organizationId, normalizedEmail, role,
                TokenHashing.sha256(token), inviterId, now, now.plus(7, ChronoUnit.DAYS)));
        return new OrganizationDtos.InvitationCreated(invitationView(invite), token);
    }

    @Transactional
    public OrganizationDtos.InvitationPage listInvitations(UUID organizationId, int page, int size) {
        Instant now = Instant.now();
        Page<OrganizationInvitation> result = invitations.findByOrganizationId(organizationId,
                PageRequest.of(page, size, Sort.by("createdAt").descending()));
        for (OrganizationInvitation invite : result.getContent()) {
            if (invite.getStatus() == InvitationStatus.PENDING && !invite.getExpiresAt().isAfter(now)) invite.expire();
        }
        return new OrganizationDtos.InvitationPage(result.getContent().stream().map(OrganizationService::invitationView).toList(),
                page, size, result.getTotalElements(), result.getTotalPages());
    }

    @Transactional
    public void cancelInvitation(UUID organizationId, UUID invitationId) {
        OrganizationInvitation invite = invitations.findByIdAndOrganizationId(invitationId, organizationId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "INVITATION_NOT_FOUND", "Invitation not found"));
        if (invite.getStatus() != InvitationStatus.PENDING) {
            throw new ApiException(HttpStatus.CONFLICT, "INVITATION_NOT_PENDING", "Invitation is no longer pending");
        }
        invite.cancel();
    }

    @Transactional(noRollbackFor = ApiException.class)
    public OrganizationDtos.AcceptedInvitation acceptInvitation(UUID userId, String email, String rawToken) {
        OrganizationInvitation invite = invitations.findByHashForUpdate(TokenHashing.sha256(rawToken))
                .orElseThrow(() -> invalidInvitation());
        if (invite.getStatus() != InvitationStatus.PENDING) throw invalidInvitation();
        if (!invite.getExpiresAt().isAfter(Instant.now())) {
            invite.expire();
            throw new InvitationExpiredException();
        }
        if (!invite.getEmail().equals(AuthService.normalizeEmail(email))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "INVITATION_EMAIL_MISMATCH", "Invitation was issued to a different account");
        }
        Organization organization = requireOrganization(invite.getOrganizationId());
        OrganizationMembership membership = memberships.findByOrganizationIdAndUserId(organization.getId(), userId).orElse(null);
        if (membership != null && membership.getStatus() == MembershipStatus.ACTIVE) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_A_MEMBER", "This user is already an organization member");
        }
        if (membership == null) memberships.save(new OrganizationMembership(organization.getId(), userId, invite.getRole(), Instant.now()));
        else membership.rejoin(invite.getRole(), Instant.now());
        invite.accept(userId);
        return new OrganizationDtos.AcceptedInvitation(organization.getId(), organization.getName(), invite.getRole());
    }

    private OrganizationMembership requireMember(UUID userId, UUID organizationId) {
        return memberships.findByOrganizationIdAndUserIdAndStatus(organizationId, userId, MembershipStatus.ACTIVE)
                .orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "ORGANIZATION_ACCESS_DENIED", "Organization access denied"));
    }

    private Organization requireOrganization(UUID id) {
        return organizations.findById(id).filter(org -> org.getStatus() == OrganizationStatus.ACTIVE)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORGANIZATION_NOT_FOUND", "Organization not found"));
    }

    private String uniqueSlug(String value) {
        String slug = value.toLowerCase().replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        if (slug.isBlank()) slug = "organization";
        if (!organizations.existsBySlug(slug)) return slug;
        String candidate;
        do { candidate = slug + "-" + UUID.randomUUID().toString().substring(0, 8); }
        while (organizations.existsBySlug(candidate));
        return candidate;
    }

    private static String randomToken() {
        byte[] bytes = new byte[32]; RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static OrganizationDtos.OrganizationView view(Organization organization) {
        return new OrganizationDtos.OrganizationView(organization.getId(), organization.getName(), organization.getSlug(),
                organization.getOwnerId(), organization.getStatus(), organization.getCreatedAt(), organization.getUpdatedAt());
    }

    private static OrganizationDtos.InvitationView invitationView(OrganizationInvitation invite) {
        return new OrganizationDtos.InvitationView(invite.getId(), invite.getOrganizationId(), invite.getEmail(), invite.getRole(),
                invite.getStatus(), invite.getInvitedBy(), invite.getCreatedAt(), invite.getExpiresAt());
    }

    private static ApiException invalidInvitation() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_INVITATION", "Invitation token is invalid");
    }
}
