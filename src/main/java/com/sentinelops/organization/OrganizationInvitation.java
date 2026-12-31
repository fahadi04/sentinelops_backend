package com.sentinelops.organization;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "organization_invitations")
public class OrganizationInvitation {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;
    @Column(nullable = false, length = 320)
    private String email;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20)
    private OrganizationRole role;
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "token_hash", nullable = false, unique = true, length = 64, columnDefinition = "char(64)")
    private String tokenHash;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20)
    private InvitationStatus status;
    @Column(name = "invited_by", nullable = false)
    private UUID invitedBy;
    @Column(name = "accepted_by")
    private UUID acceptedBy;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    protected OrganizationInvitation() { }

    public OrganizationInvitation(UUID organizationId, String email, OrganizationRole role, String tokenHash,
                                  UUID invitedBy, Instant now, Instant expiresAt) {
        this.organizationId = organizationId;
        this.email = email;
        this.role = role;
        this.tokenHash = tokenHash;
        this.invitedBy = invitedBy;
        this.createdAt = now;
        this.expiresAt = expiresAt;
        this.status = InvitationStatus.PENDING;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public String getEmail() { return email; }
    public OrganizationRole getRole() { return role; }
    public String getTokenHash() { return tokenHash; }
    public InvitationStatus getStatus() { return status; }
    public UUID getInvitedBy() { return invitedBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public void accept(UUID userId) { acceptedBy = userId; status = InvitationStatus.ACCEPTED; }
    public void cancel() { status = InvitationStatus.CANCELLED; }
    public void expire() { status = InvitationStatus.EXPIRED; }
}
