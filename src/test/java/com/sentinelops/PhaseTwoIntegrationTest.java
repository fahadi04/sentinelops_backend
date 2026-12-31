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
import com.sentinelops.alert.AlertOutboxWorker;
import com.sentinelops.alert.AlertRuleService;
import com.sentinelops.alert.AlertRuleDtos;
import com.sentinelops.incident.IncidentService;
import com.sentinelops.incident.IncidentDtos;
import com.sentinelops.notification.EscalationPolicyService;
import com.sentinelops.notification.EscalationDtos;
import com.sentinelops.notification.EscalationEngine;
import com.sentinelops.notification.NotificationService;
import com.sentinelops.common.ApiException;
import com.sentinelops.ai.AiAnalysisService;
import com.sentinelops.ai.AiChatService;
import com.sentinelops.ai.AiDtos;
import com.sentinelops.ai.FakeAiProvider;
import com.sentinelops.analytics.AnalyticsService;
import com.sentinelops.analytics.SlaDtos;
import com.sentinelops.analytics.SlaEvaluationService;
import com.sentinelops.analytics.SlaPolicyService;
import org.springframework.dao.DataIntegrityViolationException;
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
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.crypto.spec.SecretKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@Import(PhaseTwoIntegrationTest.AiTestConfiguration.class)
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
        registry.add("sentinel.alerts.scheduling.enabled", () -> false);
        registry.add("sentinelops.ai.worker.enabled", () -> false);
    }

    @Autowired AuthService authService;
    @Autowired OrganizationService organizationService;
    @Autowired ServiceManagementService serviceManagement;
    @Autowired AlertRuleService alertRules;
    @Autowired AlertOutboxWorker alertWorker;
    @Autowired IncidentService incidentService;
    @Autowired EscalationPolicyService escalationPolicies;
    @Autowired EscalationEngine escalationEngine;
    @Autowired NotificationService notificationService;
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
    @Autowired AiAnalysisService aiAnalyses;
    @Autowired AiChatService aiChat;
    @Autowired FakeAiProvider fakeAiProvider;
    @Autowired AnalyticsService analytics;
    @Autowired SlaPolicyService slaPolicies;
    @Autowired SlaEvaluationService slaEvaluation;

    @TestConfiguration(proxyBeanMethods=false)
    static class AiTestConfiguration {
        @Bean @Primary FakeAiProvider testAiProvider(){return new FakeAiProvider();}
    }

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
    void phaseSevenMigrationCreatesTenantScopedAiTables() throws Exception {
        Integer tables=jdbc.queryForObject("SELECT count(*) FROM information_schema.tables WHERE table_schema='public' AND table_name IN ('ai_analyses','ai_analysis_jobs','ai_conversations','ai_conversation_messages','ai_usage_records')",Integer.class);
        assertThat(tables).isEqualTo(5);
        AuthDtos.SessionResult owner=register("ai-disabled");
        mvc.perform(get("/api/v1/ai/usage").header("Authorization","Bearer "+owner.response().accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estimatedCost").doesNotExist());
    }

    @Test
    void phaseEightEvaluatesTenantScopedSlaAndReportsRealIncidentMetrics() throws Exception {
        Integer version=jdbc.queryForObject("SELECT max(version) FROM flyway_schema_history WHERE success=true",Integer.class);
        assertThat(version).isEqualTo(7);
        AuthDtos.SessionResult owner=register("analytics-sla");UUID org=owner.response().activeOrganization().id();UUID actor=owner.response().user().id();
        var service=serviceManagement.createService(org,actor,new ServiceDtos.CreateServiceRequest("SLA service","sla-service",null,ServiceDtos.ApplicationType.BACKEND));
        var environment=serviceManagement.createEnvironment(org,service.id(),new ServiceDtos.EnvironmentRequest(ServiceDtos.EnvironmentName.DEVELOPMENT,"development",null));
        var policy=slaPolicies.create(org,actor,new SlaDtos.PolicyRequest("Critical response",null,service.id(),environment.id(),"HIGH",120,600,true,null,"UTC"));
        var key=serviceManagement.createKey(org,actor,service.id(),environment.id(),new ServiceDtos.ApiKeyCreateRequest("sla-key",null));
        var rule=alertRules.create(org,actor,new AlertRuleDtos.RuleRequest("SLA rule",null,AlertRuleDtos.ConditionType.ANY_MATCH,1,60,3600,List.of(service.id()),List.of(environment.id()),List.of(),List.of(AlertRuleDtos.EventSeverity.HIGH),AlertRuleDtos.IncidentSeverity.HIGH));
        var event=serviceManagement.ingest(key.rawKey(),new ServiceDtos.IngestRequest("sla-event",ServiceDtos.EventType.ERROR,ServiceDtos.Severity.HIGH,"SLA smoke event","test","DEVELOPMENT",Instant.now(),null,"SlaError",null,null,null,null,null,List.of(),mapper.createObjectNode()));
        UUID outbox=jdbc.queryForObject("SELECT id FROM alert_processing_outbox WHERE event_id=?",UUID.class,event.eventId());alertWorker.process(outbox);
        var incident=incidentService.list(org,null,null,null,null,null,null,0,10,"lastSeen").items().getFirst();
        slaEvaluation.poll();assertThat(slaEvaluation.get(org,incident.id()).policyId()).isEqualTo(policy.id());
        incidentService.transition(org,actor,incident.id(),"acknowledge");slaEvaluation.poll();assertThat(slaEvaluation.get(org,incident.id()).responseStatus()).isEqualTo("MET");
        incidentService.transition(org,actor,incident.id(),"resolve");slaEvaluation.poll();assertThat(slaEvaluation.get(org,incident.id()).resolutionStatus()).isEqualTo("MET");
        var overview=analytics.overview(org,Instant.now().minusSeconds(3600),Instant.now().plusSeconds(1));assertThat(overview.totalIncidents()).isEqualTo(1);assertThat(overview.mttaSeconds()).isNotNull();assertThat(overview.firstResolutionSeconds()).isNotNull();
        assertThat(analytics.services(org,Instant.now().minusSeconds(3600),Instant.now().plusSeconds(1))).singleElement().satisfies(row->{assertThat(row.incidents()).isEqualTo(1);assertThat(row.slaApplicable()).isEqualTo(1);});
        assertThat(analytics.csvRows(org,Instant.now().minusSeconds(3600),Instant.now().plusSeconds(1))).hasSize(1);
        var breachEvent=serviceManagement.ingest(key.rawKey(),new ServiceDtos.IngestRequest("sla-breach-event",ServiceDtos.EventType.ERROR,ServiceDtos.Severity.HIGH,"Controlled SLA breach event","test","DEVELOPMENT",Instant.now(),null,"SlaBreach",null,null,null,null,null,List.of(),mapper.createObjectNode()));
        UUID breachOutbox=jdbc.queryForObject("SELECT id FROM alert_processing_outbox WHERE event_id=?",UUID.class,breachEvent.eventId());alertWorker.process(breachOutbox);
        var breachIncident=incidentService.list(org,null,null,null,null,null,null,0,10,"lastSeen").items().getFirst();slaEvaluation.poll();
        jdbc.update("UPDATE incidents SET first_seen=now()-interval '180 seconds' WHERE organization_id=? AND id=?",org,breachIncident.id());slaEvaluation.poll();
        assertThat(slaEvaluation.get(org,breachIncident.id()).responseStatus()).isEqualTo("BREACHED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notifications WHERE organization_id=? AND incident_id=? AND event_type='SLA_BREACH'",Integer.class,org,breachIncident.id())).isGreaterThan(0);
        AuthDtos.SessionResult outsider=register("analytics-outsider");assertThatThrownBy(()->slaPolicies.get(outsider.response().activeOrganization().id(),policy.id())).hasMessageContaining("SLA policy was not found");
        mvc.perform(get("/api/v1/analytics/overview").header("Authorization","Bearer "+owner.response().accessToken()).param("from",Instant.now().minusSeconds(3600).toString()).param("to",Instant.now().plusSeconds(1).toString())).andExpect(status().isOk()).andExpect(jsonPath("$.overview.totalIncidents").value(2));
    }

    @Test
    void phaseSevenQueuesVersionsRetriesPersistsChatAndRejectsCrossTenantAnalysis() {
        AuthDtos.SessionResult owner=register("ai-workflow");UUID org=owner.response().activeOrganization().id();UUID actor=owner.response().user().id();
        var service=serviceManagement.createService(org,actor,new ServiceDtos.CreateServiceRequest("AI Workflow Service","ai-workflow-service",null,ServiceDtos.ApplicationType.BACKEND));
        var environment=serviceManagement.createEnvironment(org,service.id(),new ServiceDtos.EnvironmentRequest(ServiceDtos.EnvironmentName.DEVELOPMENT,"development",null));
        var key=serviceManagement.createKey(org,actor,service.id(),environment.id(),new ServiceDtos.ApiKeyCreateRequest("AI workflow key",null));
        alertRules.create(org,actor,new AlertRuleDtos.RuleRequest("AI workflow errors",null,AlertRuleDtos.ConditionType.ANY_MATCH,1,60,3600,List.of(service.id()),List.of(environment.id()),List.of(),List.of(AlertRuleDtos.EventSeverity.HIGH),AlertRuleDtos.IncidentSeverity.HIGH));
        var firstEvent=serviceManagement.ingest(key.rawKey(),new ServiceDtos.IngestRequest("ai-workflow-1",ServiceDtos.EventType.ERROR,ServiceDtos.Severity.HIGH,"Dependency connection timeout","integration-test","DEVELOPMENT",Instant.now(),null,"TimeoutException","at client (/app/client.java:42)",null,null,null,null,List.of(),mapper.createObjectNode()));
        UUID outbox=jdbc.queryForObject("SELECT id FROM alert_processing_outbox WHERE event_id=?",UUID.class,firstEvent.eventId());alertWorker.process(outbox);
        UUID incident=incidentService.list(org,null,null,service.id(),environment.id(),null,null,0,10,"lastSeen").items().getFirst().id();
        var queued=aiAnalyses.start(org,actor,incident,false);assertThat(queued.status()).isEqualTo("PENDING");
        assertThat(aiAnalyses.start(org,actor,incident,false).id()).isEqualTo(queued.id());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_analysis_jobs WHERE analysis_id=? AND status='PENDING'",Integer.class,queued.id())).isEqualTo(1);
        aiAnalyses.processOne();var completed=aiAnalyses.get(org,queued.id());
        assertThat(completed.status()).isEqualTo("COMPLETED");assertThat(completed.result().path("summary").asText()).contains("connection timeout");
        assertThat(completed.result().path("hypotheses").get(0).path("relatedEventRefs").get(0).asText()).isEqualTo(firstEvent.eventId().toString());

        var secondEvent=serviceManagement.ingest(key.rawKey(),new ServiceDtos.IngestRequest("ai-workflow-2",ServiceDtos.EventType.ERROR,ServiceDtos.Severity.HIGH,"Dependency connection timeout","integration-test","DEVELOPMENT",Instant.now(),null,"TimeoutException","at client (/app/client.java:42)",null,null,null,null,List.of(),mapper.createObjectNode()));
        UUID secondOutbox=jdbc.queryForObject("SELECT id FROM alert_processing_outbox WHERE event_id=?",UUID.class,secondEvent.eventId());alertWorker.process(secondOutbox);
        fakeAiProvider.failNextRetryableCall();var next=aiAnalyses.start(org,actor,incident,false);assertThat(next.analysisVersion()).isEqualTo(2);
        aiAnalyses.processOne();assertThat(aiAnalyses.get(org,next.id()).status()).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT attempts FROM ai_analysis_jobs WHERE analysis_id=?",Integer.class,next.id())).isEqualTo(1);
        jdbc.update("UPDATE ai_analysis_jobs SET next_attempt_at=now() WHERE analysis_id=?",next.id());aiAnalyses.processOne();
        assertThat(aiAnalyses.get(org,next.id()).status()).isEqualTo("COMPLETED");

        var answer=aiChat.ask(org,actor,incident,"What should I inspect next?");assertThat(answer.role()).isEqualTo("ASSISTANT");
        assertThat(answer.evidenceRefs()).contains(secondEvent.eventId().toString());
        assertThat(aiChat.history(org,incident,0,20)).extracting(AiDtos.ChatMessage::role).containsExactly("USER","ASSISTANT");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_usage_records WHERE organization_id=? AND status='SUCCEEDED'",Integer.class,org)).isEqualTo(3);
        AuthDtos.SessionResult outsider=register("ai-outsider");UUID outsiderOrg=outsider.response().activeOrganization().id();
        assertThatThrownBy(()->aiAnalyses.get(outsiderOrg,queued.id())).hasMessageContaining("AI analysis was not found");
    }

    @Test
    void ingestedEventsCreateDeduplicatedIncidentAndCompleteLifecycle() {
        AuthDtos.SessionResult owner=register("phase5-owner");
        UUID org=owner.response().activeOrganization().id(); UUID actor=owner.response().user().id();
        var service=serviceManagement.createService(org,actor,new ServiceDtos.CreateServiceRequest("Phase Five Service", "phase-five-service", null, ServiceDtos.ApplicationType.BACKEND));
        var environment=serviceManagement.createEnvironment(org,service.id(),new ServiceDtos.EnvironmentRequest(ServiceDtos.EnvironmentName.DEVELOPMENT,"development",null));
        var key=serviceManagement.createKey(org,actor,service.id(),environment.id(),new ServiceDtos.ApiKeyCreateRequest("Phase Five key",null));
        escalationPolicies.create(org,actor,new EscalationDtos.PolicyRequest("Immediate owner",null,service.id(),false,true,3,List.of(new EscalationDtos.StepRequest(0,actor))));
        var rule=alertRules.create(org,actor,new AlertRuleDtos.RuleRequest("High errors",null,AlertRuleDtos.ConditionType.ANY_MATCH,1,60,3600,List.of(service.id()),List.of(environment.id()),List.of(),List.of(AlertRuleDtos.EventSeverity.HIGH),AlertRuleDtos.IncidentSeverity.HIGH));
        var first=serviceManagement.ingest(key.rawKey(),new ServiceDtos.IngestRequest("phase5-1",ServiceDtos.EventType.ERROR,ServiceDtos.Severity.HIGH,"Order 42 failed","integration-test","DEVELOPMENT",Instant.now(),null,"TypeError","at handler (/app/order.js:42)",null,null,null,null,List.of(),mapper.createObjectNode()));
        UUID firstOutbox=jdbc.queryForObject("select id from alert_processing_outbox where event_id=?",UUID.class,first.eventId());
        alertWorker.process(firstOutbox);
        escalationEngine.poll();
        assertThat(jdbc.queryForObject("select count(*) from escalation_executions where organization_id=? and status='ACTIVE'",Integer.class,org)).isEqualTo(1);
        assertThat(notificationService.unread(org,actor)).isEqualTo(1);
        var outbox=jdbc.queryForMap("select status,last_error from alert_processing_outbox where event_id=?",first.eventId());
        assertThat(outbox.get("status").toString()+" / "+outbox.get("last_error")).isEqualTo("PROCESSED / null");
        var second=serviceManagement.ingest(key.rawKey(),new ServiceDtos.IngestRequest("phase5-2",ServiceDtos.EventType.ERROR,ServiceDtos.Severity.HIGH,"Order 97 failed","integration-test","DEVELOPMENT",Instant.now(),null,"TypeError","at handler (/app/order.js:88)",null,null,null,null,List.of(),mapper.createObjectNode()));
        UUID secondOutbox=jdbc.queryForObject("select id from alert_processing_outbox where event_id=?",UUID.class,second.eventId());
        alertWorker.process(secondOutbox);
        var page=incidentService.list(org,null,null,null,null,null,null,0,25,"lastSeen");
        assertThat(page.totalElements()).isEqualTo(1);
        var incident=page.items().getFirst();
        assertThat(incident.occurrenceCount()).isEqualTo(2);
        assertThat(incidentService.events(org,incident.id())).hasSize(2);
        incidentService.assign(org,actor,incident.id(),actor);
        incidentService.transition(org,actor,incident.id(),"acknowledge");
        assertThat(jdbc.queryForObject("select count(*) from escalation_executions where incident_id=? and status='STOPPED'",Integer.class,incident.id())).isEqualTo(1);
        incidentService.transition(org,actor,incident.id(),"investigate");
        incidentService.addComment(org,actor,incident.id(),"Investigating the stack trace.");
        incidentService.transition(org,actor,incident.id(),"resolve");
        incidentService.transition(org,actor,incident.id(),"reopen");
        assertThat(incidentService.detail(org,incident.id()).status()).isEqualTo(IncidentDtos.Status.REOPENED);
        assertThat(incidentService.comments(org,incident.id())).hasSize(1);
        assertThat(incidentService.timeline(org,incident.id())).extracting(IncidentDtos.HistoryView::actionType)
                .contains("CREATED","ASSIGNED","ACKNOWLEDGED","INVESTIGATING","COMMENT_ADDED","RESOLVED","REOPENED");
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
        mvc.perform(post("/api/v1/services").header("Authorization", "Bearer " + switched.accessToken())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Denied service\",\"applicationType\":\"BACKEND\"}"))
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
        assertThatThrownBy(() -> serviceManagement.createService(org, owner.response().user().id(),
                new ServiceDtos.CreateServiceRequest("payments api", "payments-api-copy", null, ServiceDtos.ApplicationType.BACKEND)))
                .isInstanceOf(DataIntegrityViolationException.class);
        var environment = serviceManagement.createEnvironment(org, service.id(),
                new ServiceDtos.EnvironmentRequest(ServiceDtos.EnvironmentName.DEVELOPMENT, "development", "Local dev"));
        var createdKey = serviceManagement.createKey(org, owner.response().user().id(), service.id(), environment.id(),
                new ServiceDtos.ApiKeyCreateRequest("Development key", null));
        assertThat(createdKey.rawKey()).startsWith("sops_live_");
        assertThat(jdbc.queryForObject("select key_hash from service_api_keys where id=?", String.class, createdKey.key().id()))
                .isNotEqualTo(createdKey.rawKey()).hasSize(64);
        var rotatedKey = serviceManagement.rotateKey(org, owner.response().user().id(), createdKey.key().id());
        assertThat(rotatedKey.rawKey()).isNotEqualTo(createdKey.rawKey());
        var expiringKey = serviceManagement.createKey(org, owner.response().user().id(), service.id(), environment.id(),
                new ServiceDtos.ApiKeyCreateRequest("Short lived", Instant.now().plusSeconds(3600)));
        jdbc.update("update service_api_keys set expires_at = now() - interval '1 second' where id = ?", expiringKey.key().id());
        String body = """
                {"externalEventId":"request-123","eventType":"EXCEPTION","severity":"HIGH","message":"Payment handler failed","source":"payments-api","environment":"DEVELOPMENT","exceptionName":"IllegalStateException","stackTrace":"example stack","tags":["checkout"],"metadata":{"region":"test"}}
                """;
        mvc.perform(post("/api/v1/events/ingest").header("X-SentinelOps-Key", createdKey.rawKey())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/events/ingest").header("X-SentinelOps-Key", expiringKey.rawKey())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/events/ingest").header("X-SentinelOps-Key", "not-a-real-key")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/events/ingest").header("X-SentinelOps-Key", rotatedKey.rawKey())
                        .contentType(MediaType.APPLICATION_JSON).content(body.replace("DEVELOPMENT", "PRODUCTION")))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/events/ingest").header("X-SentinelOps-Key", rotatedKey.rawKey())
                        .contentType(MediaType.APPLICATION_JSON).content(" ".repeat(262_145)))
                .andExpect(status().isPayloadTooLarge());
        var response = mvc.perform(post("/api/v1/events/ingest").header("X-SentinelOps-Key", rotatedKey.rawKey())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isAccepted()).andReturn();
        String eventId = mapper.readTree(response.getResponse().getContentAsString()).get("eventId").asText();
        assertThat(mapper.readTree(response.getResponse().getContentAsString()).get("duplicate").asBoolean()).isFalse();
        var duplicate = mvc.perform(post("/api/v1/events/ingest").header("X-SentinelOps-Key", rotatedKey.rawKey())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isAccepted()).andReturn();
        assertThat(mapper.readTree(duplicate.getResponse().getContentAsString()).get("duplicate").asBoolean()).isTrue();

        mvc.perform(get("/api/v1/events/" + eventId).header("Authorization", "Bearer " + owner.response().accessToken()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/services?page=0&size=25").header("Authorization", "Bearer " + owner.response().accessToken()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].slug").value("payments-api"));
        AuthDtos.SessionResult outsider = register("service-outsider");
        mvc.perform(get("/api/v1/events/" + eventId).header("Authorization", "Bearer " + outsider.response().accessToken()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/events?severity=HIGH&page=0&size=25").header("Authorization", "Bearer " + owner.response().accessToken()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(eventId))
                .andExpect(jsonPath("$.items[0].stackTrace").doesNotExist());

        serviceManagement.changeServiceStatus(org, service.id(), ServiceDtos.ServiceStatus.PAUSED);
        mvc.perform(post("/api/v1/events/ingest").header("X-SentinelOps-Key", rotatedKey.rawKey())
                        .contentType(MediaType.APPLICATION_JSON).content(body.replace("checkout-req-8d3a", "paused-test")))
                .andExpect(status().isConflict());
        serviceManagement.changeServiceStatus(org, service.id(), ServiceDtos.ServiceStatus.ACTIVE);
        serviceManagement.updateEnvironment(org, service.id(), environment.id(), new ServiceDtos.EnvironmentUpdateRequest(
                ServiceDtos.EnvironmentName.DEVELOPMENT, "development", "Local dev", ServiceDtos.EnvironmentStatus.INACTIVE));
        mvc.perform(post("/api/v1/events/ingest").header("X-SentinelOps-Key", rotatedKey.rawKey())
                        .contentType(MediaType.APPLICATION_JSON).content(body.replace("checkout-req-8d3a", "inactive-test")))
                .andExpect(status().isConflict());
        serviceManagement.changeServiceStatus(org, service.id(), ServiceDtos.ServiceStatus.ARCHIVED);
        mvc.perform(post("/api/v1/events/ingest").header("X-SentinelOps-Key", rotatedKey.rawKey())
                        .contentType(MediaType.APPLICATION_JSON).content(body.replace("checkout-req-8d3a", "archived-test")))
                .andExpect(status().isConflict());

        serviceManagement.revokeKey(org, rotatedKey.key().id());
        mvc.perform(post("/api/v1/events/ingest").header("X-SentinelOps-Key", rotatedKey.rawKey())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void ingestionRateLimitIsEnforcedPerApiKey() {
        AuthDtos.SessionResult owner = register("rate-owner");
        UUID org = owner.response().activeOrganization().id();
        var service = serviceManagement.createService(org, owner.response().user().id(),
                new ServiceDtos.CreateServiceRequest("Rate Service", "rate-service", null, ServiceDtos.ApplicationType.WORKER));
        var environment = serviceManagement.createEnvironment(org, service.id(),
                new ServiceDtos.EnvironmentRequest(ServiceDtos.EnvironmentName.DEVELOPMENT, "development", null));
        var key = serviceManagement.createKey(org, owner.response().user().id(), service.id(), environment.id(),
                new ServiceDtos.ApiKeyCreateRequest("Rate key", null));
        for (int i=0;i<120;i++) serviceManagement.ingest(key.rawKey(), new ServiceDtos.IngestRequest(
                "rate-event-"+i, ServiceDtos.EventType.LOG, ServiceDtos.Severity.INFO, "rate test", "test", null,
                Instant.now(), null, null, null, null, null, null, null, java.util.List.of(), mapper.createObjectNode()));
        assertThatThrownBy(() -> serviceManagement.ingest(key.rawKey(), new ServiceDtos.IngestRequest(
                "rate-event-blocked", ServiceDtos.EventType.LOG, ServiceDtos.Severity.INFO, "rate test", "test", null,
                Instant.now(), null, null, null, null, null, null, null, java.util.List.of(), mapper.createObjectNode())))
                .isInstanceOf(ApiException.class).hasMessageContaining("rate limit");
    }

    private AuthDtos.SessionResult register(String prefix) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        return authService.register(new AuthDtos.RegisterRequest(prefix, prefix + "-" + suffix + "@example.test",
                PASSWORD, prefix + " organization " + suffix));
    }

}
