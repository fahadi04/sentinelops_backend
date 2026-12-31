package com.sentinelops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sentinelops.auth.AuthDtos;
import com.sentinelops.auth.AuthService;
import com.sentinelops.auth.RefreshTokenReuseException;
import com.sentinelops.auth.RefreshTokenRepository;
import com.sentinelops.auth.TokenHashing;
import com.sentinelops.organization.InvitationStatus;
import com.sentinelops.organization.InvitationExpiredException;
import com.sentinelops.organization.OrganizationInvitationRepository;
import com.sentinelops.organization.OrganizationRole;
import com.sentinelops.organization.OrganizationService;
import com.sentinelops.security.JwtService;
import com.sentinelops.service.ServiceManagementService;
import com.sentinelops.service.ServiceDtos;
import com.sentinelops.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.crypto.spec.SecretKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
class PhaseTwoIntegrationTest {
    private static final String TEST_SECRET = Base64.getEncoder().encodeToString(new byte[32]);
    private static final String PASSWORD = "Strong-Password-51!";
    private static final String ORIGIN = "http://localhost:3000";

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("sentinelops.auth.jwt-secret-base64", () -> TEST_SECRET);
        registry.add("sentinelops.auth.refresh-cookie-secure", () -> false);
    }

    @Autowired AuthService authService;
    @Autowired OrganizationService organizationService;
    @Autowired ServiceManagementService serviceManagement;
    @Autowired UserRepository users;
    @Autowired RefreshTokenRepository refreshTokens;
    @Autowired OrganizationInvitationRepository invitations;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JwtService jwtService;
    @Autowired JwtDecoder jwtDecoder;
    @Autowired JwtEncoder jwtEncoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;

    @Test
    void registrationCreatesOwnerAndStoresOnlyBcryptHash() {
        AuthDtos.SessionResult result = register("owner");
        var user = users.findById(result.response().user().id()).orElseThrow();
        assertThat(user.getPasswordHash()).isNotEqualTo(PASSWORD);
        assertThat(passwordEncoder.matches(PASSWORD, user.getPasswordHash())).isTrue();
        assertThat(result.response().activeOrganization().role()).isEqualTo(OrganizationRole.OWNER);
        assertThat(result.response().user()).doesNotHaveToString(PASSWORD);
        assertThat(refreshTokens.findByTokenHash(TokenHashing.sha256(result.refreshToken()))).isPresent();
    }

    @Test
    void duplicateEmailAndWeakPasswordAreRejected() {
        String email = "duplicate-" + UUID.randomUUID() + "@example.test";
        authService.register(new AuthDtos.RegisterRequest("duplicate", email, PASSWORD, "Dupe org"));
        assertThatThrownBy(() -> authService.register(new AuthDtos.RegisterRequest("duplicate", email, PASSWORD, "Dupe org")))
                .hasMessageContaining("already exists");
        var weak = new AuthDtos.RegisterRequest("Weak", "weak-" + UUID.randomUUID() + "@example.test",
                "short", "Weak org");
        assertThatThrownBy(() -> authService.register(weak)).hasMessageContaining("Password must be");
    }

    @Test
    void loginUsesGenericFailureAndReturnsAccessTokenAndSecureRefreshCookie() throws Exception {
        AuthDtos.SessionResult session = register("login");
        String email = session.response().user().email();
        var bad = new AuthDtos.LoginRequest(email, "Wrong-Password-51!");
        assertThatThrownBy(() -> authService.login(bad)).hasMessage("Invalid email or password");
        mvc.perform(post("/api/v1/auth/login").header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsBytes(new AuthDtos.LoginRequest(email, PASSWORD))))
                .andExpect(status().isOk())
                .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.containsString("HttpOnly")))
                .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.containsString("SameSite=Strict")));
    }

    @Test
    void refreshRotatesAndReuseRevokesTheWholeFamily() {
        AuthDtos.SessionResult session = register("rotation");
        var old = refreshTokens.findByTokenHash(TokenHashing.sha256(session.refreshToken())).orElseThrow();
        AuthDtos.RefreshResult rotated = authService.refresh(session.refreshToken());
        assertThat(rotated.refreshToken()).isNotEqualTo(session.refreshToken());
        assertThat(refreshTokens.findById(old.getId()).orElseThrow().getRevokedAt()).isNotNull();
        assertThatThrownBy(() -> authService.refresh(session.refreshToken())).isInstanceOf(RefreshTokenReuseException.class);
        var replacement = refreshTokens.findByTokenHash(TokenHashing.sha256(rotated.refreshToken())).orElseThrow();
        assertThat(replacement.getRevokedAt()).isNotNull();
        assertThatThrownBy(() -> authService.refresh(rotated.refreshToken())).hasMessageContaining("no longer valid");
    }

    @Test
    void logoutRevokesRefreshToken() {
        AuthDtos.SessionResult session = register("logout");
        authService.logout(session.refreshToken());
        assertThatThrownBy(() -> authService.refresh(session.refreshToken())).isInstanceOf(RefreshTokenReuseException.class);
    }

    @Test
    void accessJwtRejectsExpirationAndInvalidSignature() {
        Instant now = Instant.now();
        JwtClaimsSet expired = JwtClaimsSet.builder().issuer("sentinelops").subject(UUID.randomUUID().toString())
                .issuedAt(now.minusSeconds(600)).expiresAt(now.minusSeconds(300)).build();
        String expiredToken = jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), expired)).getTokenValue();
        assertThatThrownBy(() -> jwtDecoder.decode(expiredToken)).isInstanceOf(BadJwtException.class);

        byte[] badKey = new byte[32]; badKey[0] = 1;
        var wrongEncoder = new org.springframework.security.oauth2.jwt.NimbusJwtEncoder(
                new com.nimbusds.jose.jwk.source.ImmutableSecret<>(new SecretKeySpec(badKey, "HmacSHA256")));
        String forged = wrongEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),
                JwtClaimsSet.builder().issuer("sentinelops").subject(UUID.randomUUID().toString())
                        .issuedAt(now).expiresAt(now.plusSeconds(300)).build())).getTokenValue();
        assertThatThrownBy(() -> jwtDecoder.decode(forged)).isInstanceOf(BadJwtException.class);
    }

    @Test
    void organizationCreationAndSwitchingRequireMembership() {
        AuthDtos.SessionResult session = register("switcher");
        UUID userId = session.response().user().id();
        var other = organizationService.create(userId, "Second Organization " + UUID.randomUUID());
        var switched = authService.switchOrganization(userId, other.id(), session.refreshToken());
        assertThat(switched.activeOrganization().id()).isEqualTo(other.id());
        var refreshed = authService.refresh(session.refreshToken());
        assertThat(refreshed.response().activeOrganization().id()).isEqualTo(other.id());

        AuthDtos.SessionResult outsider = register("outsider");
        assertThatThrownBy(() -> authService.switchOrganization(outsider.response().user().id(), other.id(), outsider.refreshToken()))
                .hasMessageContaining("access denied");
    }

    @Test
    void invitationAcceptsOnlyTheInvitedUserAndCannotBeReused() {
        AuthDtos.SessionResult owner = register("inviter");
        AuthDtos.SessionResult invitee = register("invitee");
        UUID organizationId = owner.response().activeOrganization().id();
        var invitation = organizationService.invite(organizationId, owner.response().user().id(),
                invitee.response().user().email(), OrganizationRole.RESPONDER);
        assertThat(invitations.findById(invitation.invitation().id()).orElseThrow().getTokenHash())
                .isNotEqualTo(invitation.token());
        assertThatThrownBy(() -> organizationService.acceptInvitation(owner.response().user().id(),
                owner.response().user().email(), invitation.token())).hasMessageContaining("different account");
        var accepted = organizationService.acceptInvitation(invitee.response().user().id(), invitee.response().user().email(), invitation.token());
        assertThat(accepted.role()).isEqualTo(OrganizationRole.RESPONDER);
        assertThatThrownBy(() -> organizationService.acceptInvitation(invitee.response().user().id(),
                invitee.response().user().email(), invitation.token())).hasMessageContaining("invalid");
        assertThat(invitations.findById(invitation.invitation().id()).orElseThrow().getStatus()).isEqualTo(InvitationStatus.ACCEPTED);
    }

    @Test
    void expiredInvitationIsPersistedAsExpired() {
        AuthDtos.SessionResult owner = register("expire-owner");
        AuthDtos.SessionResult invitee = register("expire-invitee");
        var invitation = organizationService.invite(owner.response().activeOrganization().id(), owner.response().user().id(),
                invitee.response().user().email(), OrganizationRole.VIEWER);
        jdbc.update("update organization_invitations set expires_at = now() - interval '1 minute' where id = ?", invitation.invitation().id());
        assertThatThrownBy(() -> organizationService.acceptInvitation(invitee.response().user().id(),
                invitee.response().user().email(), invitation.token())).isInstanceOf(InvitationExpiredException.class);
        assertThat(invitations.findById(invitation.invitation().id()).orElseThrow().getStatus()).isEqualTo(InvitationStatus.EXPIRED);
    }

    @Test
    void viewerCannotManageOrganizationAndForgedTenantClaimCannotGrantMembership() throws Exception {
        AuthDtos.SessionResult owner = register("role-owner");
        AuthDtos.SessionResult viewer = register("role-viewer");
        UUID organizationId = owner.response().activeOrganization().id();
        var invitation = organizationService.invite(organizationId, owner.response().user().id(),
                viewer.response().user().email(), OrganizationRole.VIEWER);
        organizationService.acceptInvitation(viewer.response().user().id(), viewer.response().user().email(), invitation.token());
        var switched = authService.switchOrganization(viewer.response().user().id(), organizationId, viewer.refreshToken());

        mvc.perform(get("/api/v1/organizations/current").header("Authorization", "Bearer " + switched.accessToken()))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/organizations/current/invitations").header("Authorization", "Bearer " + switched.accessToken())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"nope@example.test\",\"role\":\"VIEWER\"}"))
                .andExpect(status().isForbidden());

        AuthDtos.SessionResult outsider = register("cross-tenant");
        String forgedTenantToken = jwtService.issue(users.findById(outsider.response().user().id()).orElseThrow(), organizationId, OrganizationRole.OWNER);
        mvc.perform(get("/api/v1/organizations/current").header("Authorization", "Bearer " + forgedTenantToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void serviceEnvironmentKeyAndEventIngestionAreTenantScopedAndIdempotent() throws Exception {
        AuthDtos.SessionResult owner = register("service-owner");
        UUID org = owner.response().activeOrganization().id();
        var service = serviceManagement.createService(org, owner.response().user().id(),
                new ServiceDtos.CreateServiceRequest("Payments API", "payments-api", "Payment backend", ServiceDtos.ApplicationType.BACKEND));
        var environment = serviceManagement.createEnvironment(org, service.id(),
                new ServiceDtos.EnvironmentRequest(ServiceDtos.EnvironmentName.DEVELOPMENT, "development", "Local dev"));
        var createdKey = serviceManagement.createKey(org, owner.response().user().id(), service.id(), environment.id(),
                new ServiceDtos.ApiKeyCreateRequest("Development key", null));
        assertThat(createdKey.rawKey()).startsWith("sops_live_");
        assertThat(jdbc.queryForObject("select key_hash from service_api_keys where id=?", String.class, createdKey.key().id()))
                .isNotEqualTo(createdKey.rawKey()).hasSize(64);

        String body = """
                {"externalEventId":"request-123","eventType":"EXCEPTION","severity":"HIGH","message":"Payment handler failed","source":"payments-api","environment":"DEVELOPMENT","exceptionName":"IllegalStateException","stackTrace":"example stack","tags":["checkout"],"metadata":{"region":"test"}}
                """;
        var response = mvc.perform(post("/api/v1/events/ingest").header("X-SentinelOps-Key", createdKey.rawKey())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isAccepted()).andReturn();
        String eventId = mapper.readTree(response.getResponse().getContentAsString()).get("eventId").asText();
        assertThat(mapper.readTree(response.getResponse().getContentAsString()).get("duplicate").asBoolean()).isFalse();
        var duplicate = mvc.perform(post("/api/v1/events/ingest").header("X-SentinelOps-Key", createdKey.rawKey())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isAccepted()).andReturn();
        assertThat(mapper.readTree(duplicate.getResponse().getContentAsString()).get("duplicate").asBoolean()).isTrue();

        mvc.perform(get("/api/v1/events/" + eventId).header("Authorization", "Bearer " + owner.response().accessToken()))
                .andExpect(status().isOk());
        AuthDtos.SessionResult outsider = register("service-outsider");
        mvc.perform(get("/api/v1/events/" + eventId).header("Authorization", "Bearer " + outsider.response().accessToken()))
                .andExpect(status().isNotFound());

        serviceManagement.revokeKey(org, createdKey.key().id());
        mvc.perform(post("/api/v1/events/ingest").header("X-SentinelOps-Key", createdKey.rawKey())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
    }

    private AuthDtos.SessionResult register(String prefix) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        return authService.register(new AuthDtos.RegisterRequest(prefix, prefix + "-" + suffix + "@example.test",
                PASSWORD, prefix + " organization " + suffix));
    }

}
