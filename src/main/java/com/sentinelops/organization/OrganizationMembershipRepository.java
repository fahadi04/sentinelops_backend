package com.sentinelops.organization;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrganizationMembershipRepository extends JpaRepository<OrganizationMembership, UUID> {
    Optional<OrganizationMembership> findByOrganizationIdAndUserIdAndStatus(UUID organizationId, UUID userId, MembershipStatus status);
    Optional<OrganizationMembership> findByOrganizationIdAndUserId(UUID organizationId, UUID userId);
    Page<OrganizationMembership> findByOrganizationIdAndStatus(UUID organizationId, MembershipStatus status, Pageable pageable);
    List<OrganizationMembership> findByUserIdAndStatusOrderByCreatedAtAsc(UUID userId, MembershipStatus status);
    boolean existsByOrganizationIdAndUserIdAndStatus(UUID organizationId, UUID userId, MembershipStatus status);
}
