package com.sentinelops.auth;

import com.sentinelops.common.ApiException;
import com.sentinelops.organization.MembershipStatus;
import com.sentinelops.organization.Organization;
import com.sentinelops.organization.OrganizationMembership;
import com.sentinelops.organization.OrganizationMembershipRepository;
import com.sentinelops.organization.OrganizationRepository;
import com.sentinelops.organization.OrganizationRole;
import com.sentinelops.organization.OrganizationStatus;
import com.sentinelops.security.JwtService;
import com.sentinelops.user.AccountStatus;
import com.sentinelops.user.UserAccount;
import com.sentinelops.user.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;

@Service
public class AuthService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final UserRepository users;
    private final OrganizationRepository organizations;
    private final OrganizationMembershipRepository memberships;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final long refreshTokenDays;

    public AuthService(UserRepository users, OrganizationRepository organizations,
                       OrganizationMembershipRepository memberships, RefreshTokenRepository refreshTokens,
                       PasswordEncoder passwordEncoder, JwtService jwtService,
                       @Value("${sentinelops.auth.refresh-token-days:30}") long refreshTokenDays) {
        this.users = users;
        this.organizations = organizations;
        this.memberships = memberships;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.refreshTokenDays = refreshTokenDays;
    }

    @Transactional
    public AuthDtos.SessionResult register(AuthDtos.RegisterRequest request) {
        String email = normalizeEmail(request.email());
        if (users.existsByEmail(email)) throw new ApiException(HttpStatus.CONFLICT, "EMAIL_ALREADY_REGISTERED", "An account already exists for this email");
        validatePassword(request.password());
        Instant now = Instant.now();
        UserAccount user = users.saveAndFlush(new UserAccount(request.name().trim(), email, passwordEncoder.encode(request.password()), now));
        String name = request.organizationName().trim();
        Organization organization = organizations.saveAndFlush(new Organization(name, uniqueSlug(name), user.getId(), now));
        OrganizationMembership membership = memberships.saveAndFlush(new OrganizationMembership(
                organization.getId(), user.getId(), OrganizationRole.OWNER, now));
        String refresh = createRefreshToken(user.getId(), organization.getId(), UUID.randomUUID(), now);
        return new AuthDtos.SessionResult(new AuthDtos.AuthResponse(jwtService.issue(user, organization.getId(), membership.getRole()),
                "Bearer", jwtService.expiresInSeconds(), userView(user), organizationView(organization, membership)), refresh);
    }

    @Transactional
    public AuthDtos.SessionResult login(AuthDtos.LoginRequest request) {
        UserAccount user = users.findByEmail(normalizeEmail(request.email())).orElse(null);
        if (user == null || !passwordEncoder.matches(request.password(), user.getPasswordHash()) || user.getStatus() != AccountStatus.ACTIVE) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Invalid email or password");
        }
        OrganizationMembership membership = memberships.findByUserIdAndStatusOrderByCreatedAtAsc(user.getId(), MembershipStatus.ACTIVE)
                .stream().findFirst().orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Invalid email or password"));
        Organization organization = organizations.findById(membership.getOrganizationId())
                .filter(item -> item.getStatus() == OrganizationStatus.ACTIVE)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Invalid email or password"));
        String refresh = createRefreshToken(user.getId(), organization.getId(), UUID.randomUUID(), Instant.now());
        return new AuthDtos.SessionResult(new AuthDtos.AuthResponse(jwtService.issue(user, organization.getId(), membership.getRole()),
                "Bearer", jwtService.expiresInSeconds(), userView(user), organizationView(organization, membership)), refresh);
    }

    @Transactional(noRollbackFor = ApiException.class)
    public AuthDtos.RefreshResult refresh(String rawToken) {
        Instant now = Instant.now();
        RefreshToken current = refreshTokens.findByHashForUpdate(TokenHashing.sha256(rawToken))
                .orElseThrow(() -> invalidRefresh());
        if (current.getRevokedAt() != null) {
            refreshTokens.revokeFamily(current.getFamilyId(), now);
            throw new RefreshTokenReuseException();
        }
        if (!current.getExpiresAt().isAfter(now)) {
            current.revoke(now, null);
            refreshTokens.save(current);
            throw invalidRefresh();
        }
        UserAccount user = users.findById(current.getUserId()).filter(item -> item.getStatus() == AccountStatus.ACTIVE)
                .orElseThrow(() -> invalidRefresh());
        OrganizationMembership membership = memberships.findByOrganizationIdAndUserIdAndStatus(
                        current.getActiveOrganizationId(), user.getId(), MembershipStatus.ACTIVE)
                .orElseThrow(() -> invalidRefresh());
        Organization organization = organizations.findById(current.getActiveOrganizationId())
                .filter(item -> item.getStatus() == OrganizationStatus.ACTIVE).orElseThrow(() -> invalidRefresh());

        String replacementRaw = randomToken();
        RefreshToken replacement = refreshTokens.saveAndFlush(new RefreshToken(user.getId(), current.getFamilyId(),
                current.getActiveOrganizationId(), TokenHashing.sha256(replacementRaw), now, now.plus(refreshTokenDays, ChronoUnit.DAYS)));
        current.revoke(now, replacement.getId());
        refreshTokens.save(current);
        return new AuthDtos.RefreshResult(new AuthDtos.AccessTokenResponse(jwtService.issue(user, organization.getId(), membership.getRole()),
                "Bearer", jwtService.expiresInSeconds(), organizationView(organization, membership)), replacementRaw);
    }

    @Transactional(noRollbackFor = ApiException.class)
    public void logout(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) return;
        RefreshToken token = refreshTokens.findByHashForUpdate(TokenHashing.sha256(rawToken)).orElse(null);
        if (token == null) return;
        if (token.getRevokedAt() != null) {
            refreshTokens.revokeFamily(token.getFamilyId(), Instant.now());
            return;
        }
        token.revoke(Instant.now(), null);
        refreshTokens.save(token);
    }

    @Transactional(noRollbackFor = ApiException.class)
    public AuthDtos.AccessTokenResponse switchOrganization(UUID userId, UUID organizationId, String rawRefreshToken) {
        OrganizationMembership membership = memberships.findByOrganizationIdAndUserIdAndStatus(
                        organizationId, userId, MembershipStatus.ACTIVE)
                .orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "ORGANIZATION_ACCESS_DENIED", "Organization access denied"));
        Organization organization = organizations.findById(organizationId)
                .filter(item -> item.getStatus() == OrganizationStatus.ACTIVE)
                .orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "ORGANIZATION_ACCESS_DENIED", "Organization access denied"));
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) throw invalidRefresh();
        RefreshToken session = refreshTokens.findByHashForUpdate(TokenHashing.sha256(rawRefreshToken)).orElseThrow(() -> invalidRefresh());
        if (!session.getUserId().equals(userId) || !session.isUsableAt(Instant.now())) throw invalidRefresh();
        session.switchOrganization(organizationId);
        refreshTokens.save(session);
        UserAccount user = users.findById(userId).orElseThrow(() -> invalidRefresh());
        return new AuthDtos.AccessTokenResponse(jwtService.issue(user, organizationId, membership.getRole()),
                "Bearer", jwtService.expiresInSeconds(), organizationView(organization, membership));
    }

    @Transactional(readOnly = true)
    public AuthDtos.CurrentUserResponse currentUser(UUID userId, UUID organizationId) {
        UserAccount user = users.findById(userId).filter(item -> item.getStatus() == AccountStatus.ACTIVE)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "ACCOUNT_UNAVAILABLE", "Account is not available"));
        OrganizationMembership membership = memberships.findByOrganizationIdAndUserIdAndStatus(
                        organizationId, userId, MembershipStatus.ACTIVE)
                .orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "ORGANIZATION_ACCESS_DENIED", "Organization access denied"));
        Organization organization = organizations.findById(organizationId)
                .filter(item -> item.getStatus() == OrganizationStatus.ACTIVE)
                .orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "ORGANIZATION_ACCESS_DENIED", "Organization access denied"));
        return new AuthDtos.CurrentUserResponse(user.getId(), user.getName(), user.getEmail(), user.getStatus(),
                organizationView(organization, membership), membership.getRole(), membership.getStatus());
    }

    public long refreshLifetimeSeconds() { return refreshTokenDays * 24 * 60 * 60; }

    public static String normalizeEmail(String email) { return email.trim().toLowerCase(Locale.ROOT); }

    public static void validatePassword(String password) {
        int bytes = password.getBytes(StandardCharsets.UTF_8).length;
        boolean valid = password.length() >= 12 && bytes <= 72
                && password.chars().anyMatch(Character::isUpperCase)
                && password.chars().anyMatch(Character::isLowerCase)
                && password.chars().anyMatch(Character::isDigit)
                && password.chars().anyMatch(ch -> !Character.isLetterOrDigit(ch));
        if (!valid) throw new ApiException(HttpStatus.BAD_REQUEST, "WEAK_PASSWORD",
                "Password must be 12–72 UTF-8 bytes and include uppercase, lowercase, number, and symbol characters");
    }

    private String createRefreshToken(UUID userId, UUID organizationId, UUID familyId, Instant now) {
        String raw = randomToken();
        refreshTokens.save(new RefreshToken(userId, familyId, organizationId, TokenHashing.sha256(raw), now,
                now.plus(refreshTokenDays, ChronoUnit.DAYS)));
        return raw;
    }

    private String uniqueSlug(String value) {
        String slug = value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        if (slug.isBlank()) slug = "organization";
        if (!organizations.existsBySlug(slug)) return slug;
        String candidate;
        do { candidate = slug + "-" + UUID.randomUUID().toString().substring(0, 8); }
        while (organizations.existsBySlug(candidate));
        return candidate;
    }

    private static String randomToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static AuthDtos.UserSummary userView(UserAccount user) {
        return new AuthDtos.UserSummary(user.getId(), user.getName(), user.getEmail(), user.getStatus());
    }

    public static AuthDtos.OrganizationSummary organizationView(Organization organization, OrganizationMembership membership) {
        return new AuthDtos.OrganizationSummary(organization.getId(), organization.getName(), organization.getSlug(),
                organization.getStatus(), membership.getRole(), membership.getStatus());
    }

    private static ApiException invalidRefresh() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN", "Refresh session is invalid or expired");
    }
}
