package com.sentinelops.auth;

import com.sentinelops.organization.MembershipStatus;
import com.sentinelops.organization.OrganizationRole;
import com.sentinelops.organization.OrganizationStatus;
import com.sentinelops.user.AccountStatus;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class AuthDtos {
    private AuthDtos() { }

    public record RegisterRequest(@NotBlank @Size(max = 120) String name,
                                  @NotBlank @Email @Size(max = 320) String email,
                                  @NotBlank @Size(min = 12, max = 72) String password,
                                  @NotBlank @Size(max = 120) String organizationName) { }
    public record LoginRequest(@NotBlank @Email @Size(max = 320) String email, @NotBlank String password) { }
    public record RefreshRequest() { }
    public record UserSummary(UUID id, String name, String email, AccountStatus status) { }
    public record OrganizationSummary(UUID id, String name, String slug, OrganizationStatus status,
                                      OrganizationRole role, MembershipStatus membershipStatus) { }
    public record AuthResponse(String accessToken, String tokenType, long expiresIn, UserSummary user,
                               OrganizationSummary activeOrganization) { }
    public record CurrentUserResponse(UUID id, String name, String email, AccountStatus accountStatus,
                                      OrganizationSummary activeOrganization, OrganizationRole role,
                                      MembershipStatus membershipStatus) { }
    public record AccessTokenResponse(String accessToken, String tokenType, long expiresIn,
                                      OrganizationSummary activeOrganization) { }
    public record SessionResult(AuthResponse response, String refreshToken) { }
    public record RefreshResult(AccessTokenResponse response, String refreshToken) { }
    public record LogoutResponse(String status) { }
}
