package com.sentinelops.organization;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface OrganizationInvitationRepository extends JpaRepository<OrganizationInvitation, UUID> {
    boolean existsByOrganizationIdAndEmailAndStatus(UUID organizationId, String email, InvitationStatus status);
    Optional<OrganizationInvitation> findByOrganizationIdAndEmailAndStatus(UUID organizationId, String email, InvitationStatus status);
    Page<OrganizationInvitation> findByOrganizationId(UUID organizationId, Pageable pageable);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select invite from OrganizationInvitation invite where invite.tokenHash = :hash")
    Optional<OrganizationInvitation> findByHashForUpdate(@Param("hash") String hash);
    Optional<OrganizationInvitation> findByIdAndOrganizationId(UUID id, UUID organizationId);
}
