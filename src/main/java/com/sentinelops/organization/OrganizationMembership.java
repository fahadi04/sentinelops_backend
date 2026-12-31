package com.sentinelops.organization;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "organization_memberships", uniqueConstraints =
        @UniqueConstraint(name = "uq_organization_membership", columnNames = {"organization_id", "user_id"}))
public class OrganizationMembership {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;
    @Column(name = "user_id", nullable = false)
    private UUID userId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20)
    private OrganizationRole role;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20)
    private MembershipStatus status;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected OrganizationMembership() { }

    public OrganizationMembership(UUID organizationId, UUID userId, OrganizationRole role, Instant now) {
        this.organizationId = organizationId;
        this.userId = userId;
        this.role = role;
        this.status = MembershipStatus.ACTIVE;
        this.createdAt = now;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getUserId() { return userId; }
    public OrganizationRole getRole() { return role; }
    public MembershipStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public void leave() { status = MembershipStatus.LEFT; }
    public void rejoin(OrganizationRole value, Instant now) { role = value; status = MembershipStatus.ACTIVE; createdAt = now; }
    public void changeRole(OrganizationRole value) { role = value; }
}
