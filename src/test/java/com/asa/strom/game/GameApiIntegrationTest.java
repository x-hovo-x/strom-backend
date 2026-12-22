package com.asa.strom.game;

import com.asa.strom.game.domain.CampaignContent;
import com.asa.strom.game.domain.CampaignPublication;
import com.asa.strom.model.User;
import com.asa.strom.repository.UserRepository;
import com.asa.strom.security.JwtService;
import com.asa.strom.service.VerificationMailer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class GameApiIntegrationTest {
    private static final String TEST_DATABASE = "strom_integration_" + UUID.randomUUID().toString().replace("-", "");

    @DynamicPropertySource
    static void useIsolatedMongoDatabase(DynamicPropertyRegistry registry) {
        String configuredUri = System.getenv().getOrDefault("MONGODB_URI", "mongodb://127.0.0.1:27018");
        String host = URI.create(configuredUri).getHost();
        if (!"localhost".equalsIgnoreCase(host) && !"127.0.0.1".equals(host) && !"::1".equals(host)) {
            throw new IllegalStateException("Integration tests require a loopback-only disposable MongoDB URI");
        }
        URI parsedUri = URI.create(configuredUri);
        String baseUri = parsedUri.getScheme() + "://" + parsedUri.getRawAuthority();
        registry.add("spring.mongodb.uri", () -> baseUri + "/" + TEST_DATABASE);
    }

    @Value("${local.server.port}")
    private int port;

    private final HttpClient client = HttpClient.newHttpClient();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    @Autowired private MongoTemplate mongo;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private UserRepository userRepository;
    @Autowired private JwtService jwtService;
    @MockitoBean private VerificationMailer verificationMailer;
    private CampaignContent campaignFixture;
    private long campaignRevision;

    @BeforeEach
    void ensureCampaignIsPublished() throws Exception {
        CampaignPublication current = mongo.findById("active", CampaignPublication.class);
        if (current == null) {
            campaignFixture = jsonMapper.readValue(new org.springframework.core.io.ClassPathResource("fixtures/campaign.json").getInputStream(), CampaignContent.class);
            current = mongo.insert(new CampaignPublication("active", 1, campaignFixture, Instant.now(), "integration-test"));
        } else {
            campaignFixture = jsonMapper.readValue(new org.springframework.core.io.ClassPathResource("fixtures/campaign.json").getInputStream(), CampaignContent.class);
        }
        campaignRevision = current.revision();
    }

    @AfterAll
    void removeOnlyThisRunDatabase() {
        mongo.getMongoDatabaseFactory().getMongoDatabase().drop();
    }

    @Test
    void publicCampaignAndCatalogUseTypedContentDtos() throws Exception {
        List<Map<String, Object>> levels = array(call("/api/game/campaign", "GET", null, null));
        List<Map<String, Object>> components = array(call("/api/game/components", "GET", null, null));

        assertEquals(100, levels.size());
        assertEquals(1, ((Number) levels.getFirst().get("id")).intValue());
        assertTrue(levels.getFirst().get("title") instanceof Map<?, ?>);
        assertEquals("battery", components.getFirst().get("type"));
        assertTrue(components.getFirst().get("terminals") instanceof List<?>);
        assertEquals(1, ((Number) body(call("/api/game/campaign/1", "GET", null, null)).get("id")).intValue());
    }

    @Test
    void publishingUsesSeparateCollectionAndLeavesOldLessonDocumentsUntouched() throws Exception {
        long oldLevelCount = mongo.count(new Query(), "game_levels");
        int response = call("/api/admin/campaign", "GET", null, null).statusCode();
        assertEquals(401, response);
        assertEquals(oldLevelCount, mongo.count(new Query(), "game_levels"));
        assertNotNull(mongo.findById("active", CampaignPublication.class));
    }

    @Test
    void campaignChangesRequireStoredAdminRoleAndRejectClientRoleClaims() throws Exception {
        String userToken = register();
        Map<String, Object> spoofedRequest = Map.of("roles", List.of("ADMIN"), "expectedRevision", campaignRevision,
            "content", campaignFixture);
        assertEquals(403, call("/api/admin/campaign", "PUT", spoofedRequest, userToken).statusCode());
        assertEquals(403, call("/api/admin/campaign", "GET", null, userToken).statusCode());

        Map<String, Object> profile = body(call("/api/auth/me", "GET", null, userToken));
        String userId = (String) profile.get("userId");
        mongo.updateFirst(Query.query(Criteria.where("_id").is(userId)),
            new Update().set("roles", List.of("USER", "ADMIN")), "users");

        HttpResponse<String> publish = call("/api/admin/campaign", "PUT", Map.of(
            "expectedRevision", campaignRevision, "content", campaignFixture
        ), userToken);
        assertEquals(200, publish.statusCode());
        assertEquals(campaignRevision + 1, ((Number) body(publish).get("revision")).intValue());
        assertEquals(409, call("/api/admin/campaign", "PUT", Map.of(
            "expectedRevision", campaignRevision, "content", campaignFixture
        ), userToken).statusCode());
    }

    @Test
    void preferencesAndSavedCircuitsAreIsolatedByAuthenticatedAccount() throws Exception {
        String owner = register();
        String other = register();

        assertEquals("de", body(call("/api/game/settings", "GET", null, owner)).get("language"));
        assertEquals("ru", body(call("/api/game/settings", "PUT", Map.of("language", "ru"), owner)).get("language"));
        assertEquals("ru", body(call("/api/game/settings", "GET", null, owner)).get("language"));

        Map<String, Object> saved = body(call("/api/game/circuits", "POST", Map.of(
            "clientId", "integration-save", "title", "Integration circuit", "levelId", 1,
            "circuit", circuit(true)
        ), owner));
        String savedId = (String) saved.get("id");
        assertTrue(savedId != null && !savedId.isBlank());
        assertEquals(1, array(call("/api/game/circuits", "GET", null, owner)).size());
        assertEquals(0, array(call("/api/game/circuits", "GET", null, other)).size());
        assertEquals(404, call("/api/game/circuits/" + savedId, "DELETE", null, other).statusCode());
        assertEquals(401, call("/api/game/settings", "GET", null, null).statusCode());
    }

    @Test
    void validatedResultsAreServerScoredAndRetryIdsDoNotInflateAttempts() throws Exception {
        String user = register();
        Map<String, Object> payload = Map.of(
            "levelId", 1, "circuit", circuit(true), "hintsUsed", 0, "timeSec", 12, "submissionId", "retry-safe-result"
        );

        Map<String, Object> first = body(call("/api/game/results", "POST", payload, user));
        assertEquals(true, first.get("valid"));
        assertEquals(true, first.get("completed"));
        assertEquals(3, ((Number) first.get("stars")).intValue());
        assertEquals(30, ((Number) first.get("xp")).intValue());
        call("/api/game/results", "POST", payload, user);
        List<Map<String, Object>> progress = array(call("/api/game/progress", "GET", null, user));
        assertEquals(1, ((Number) progress.getFirst().get("attempts")).intValue());

        Map<String, Object> openResult = Map.of(
            "levelId", 1, "circuit", circuit(false), "hintsUsed", 0, "timeSec", 12, "submissionId", "open-circuit-result"
        );
        Map<String, Object> failed = body(call("/api/game/results", "POST", openResult, register()));
        assertEquals(false, failed.get("valid"));
        assertFalse(Boolean.TRUE.equals(failed.get("completed")));
        assertEquals(0, ((Number) failed.get("stars")).intValue());
    }

    @Test
    void guestValidationIsPublicAndDoesNotPersistProgress() throws Exception {
        Map<String, Object> payload = Map.of("levelId", 1, "circuit", circuit(true), "hintsUsed", 0);
        HttpResponse<String> response = call("/api/game/validate", "POST", payload, null);
        Map<String, Object> evaluation = body(response);

        assertEquals(200, response.statusCode());
        assertEquals(true, evaluation.get("complete"));
        Map<?, ?> score = (Map<?, ?>) evaluation.get("score");
        assertEquals(3, ((Number) score.get("stars")).intValue());
        assertEquals(0, array(call("/api/game/progress", "GET", null, register())).size());
        assertEquals(400, call("/api/game/validate", "POST", Map.of("levelId", 1, "circuit", Map.of("components", List.of(), "wires", List.of(
            Map.of("id", "bad", "from", "missing:p", "to", "missing:n"))), "hintsUsed", 0), null).statusCode());
    }

    @Test
    void registrationRequiresEmailConfirmationAndVerificationTokensAreSingleUse() throws Exception {
        when(verificationMailer.isConfigured()).thenReturn(true);
        when(verificationMailer.send(anyString(), anyString(), anyString())).thenReturn(true);
        String username = "verify" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        String email = username + "@example.test";
        HttpResponse<String> registration = call("/api/auth/register", "POST", Map.of(
            "username", username, "displayName", "Verification", "password", "temporary-qa-password",
            "email", email, "language", "en"
        ), null);
        assertEquals(201, registration.statusCode());
        assertFalse(body(registration).containsKey("token"));
        assertEquals(true, body(registration).get("accepted"));
        assertEquals(true, body(registration).get("emailSent"));
        assertEquals(403, call("/api/auth/login", "POST", Map.of("username", username, "password", "temporary-qa-password"), null).statusCode());
        User pendingAccount = userRepository.findByUsername(username).orElseThrow();
        String oldUnverifiedSession = jwtService.generateToken(pendingAccount.getId(), pendingAccount.getUsername());
        assertEquals(401, call("/api/game/settings", "GET", null, oldUnverifiedSession).statusCode());

        ArgumentCaptor<String> tokenCaptor = ArgumentCaptor.forClass(String.class);
        verify(verificationMailer).send(eq(email), tokenCaptor.capture(), eq("en"));
        String token = tokenCaptor.getValue();
        assertNotNull(token);
        assertFalse(body(registration).containsValue(token));
        assertEquals(200, call("/api/auth/verify", "POST", Map.of("token", token), null).statusCode());
        assertEquals(400, call("/api/auth/verify", "POST", Map.of("token", token), null).statusCode());

        HttpResponse<String> login = call("/api/auth/login", "POST", Map.of("username", username, "password", "temporary-qa-password"), null);
        assertEquals(200, login.statusCode());
        String verifiedSession = (String) body(login).get("token");
        Map<String, Object> laterMission = Map.of("levelId", 6, "circuit", circuit(true), "hintsUsed", 0);
        assertEquals(403, call("/api/game/validate", "POST", laterMission, null).statusCode());
        assertEquals(200, call("/api/game/validate", "POST", laterMission, verifiedSession).statusCode());
    }

    @Test
    void expiredVerificationTokensAreRejectedAndResendReplacesTheOldToken() throws Exception {
        when(verificationMailer.isConfigured()).thenReturn(true);
        when(verificationMailer.send(anyString(), anyString(), anyString())).thenReturn(true);
        String username = "resend" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        String email = username + "@example.test";
        call("/api/auth/register", "POST", Map.of("username", username, "displayName", "Resend",
            "password", "temporary-qa-password", "email", email), null);
        ArgumentCaptor<String> firstTokens = ArgumentCaptor.forClass(String.class);
        verify(verificationMailer).send(eq(email), firstTokens.capture(), eq("de"));
        String firstToken = firstTokens.getValue();
        mongo.updateFirst(Query.query(Criteria.where("username").is(username)), new Update()
            .set("verificationExpiresAt", Instant.now().minusSeconds(1))
            .set("verificationLastSentAt", Instant.now().minusSeconds(120)), "users");
        assertEquals(400, call("/api/auth/verify", "POST", Map.of("token", firstToken), null).statusCode());

        assertEquals(200, call("/api/auth/verification/resend", "POST", Map.of(
            "username", username, "password", "temporary-qa-password"), null).statusCode());
        ArgumentCaptor<String> tokens = ArgumentCaptor.forClass(String.class);
        verify(verificationMailer, times(2)).send(eq(email), tokens.capture(), eq("de"));
        List<String> allTokens = tokens.getAllValues();
        assertEquals(2, allTokens.size());
        String secondToken = allTokens.getLast();
        assertNotEquals(firstToken, secondToken);
        assertEquals(400, call("/api/auth/verify", "POST", Map.of("token", firstToken), null).statusCode());
        assertEquals(200, call("/api/auth/verify", "POST", Map.of("token", secondToken), null).statusCode());
    }

    @Test
    void existingAccountsCanAttachAnEmailWithoutReceivingAnUnverifiedSession() throws Exception {
        when(verificationMailer.isConfigured()).thenReturn(true);
        when(verificationMailer.send(anyString(), anyString(), anyString())).thenReturn(true);
        String username = "legacy" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        String password = "temporary-qa-password";
        mongo.save(new User(username, passwordEncoder.encode(password), username));

        HttpResponse<String> attach = call("/api/auth/email/attach", "POST", Map.of(
            "username", username, "password", password, "email", username + "@example.test", "language", "ru"
        ), null);
        assertEquals(200, attach.statusCode());
        assertEquals(403, call("/api/auth/login", "POST", Map.of("username", username, "password", password), null).statusCode());
        ArgumentCaptor<String> token = ArgumentCaptor.forClass(String.class);
        verify(verificationMailer).send(eq(username + "@example.test"), token.capture(), eq("ru"));
        assertEquals(200, call("/api/auth/verify", "POST", Map.of("token", token.getValue()), null).statusCode());
        assertEquals(200, call("/api/auth/login", "POST", Map.of("username", username, "password", password), null).statusCode());
    }

    @Test
    void prerequisiteChecksRejectAnUncompletedLevel() throws Exception {
        HttpResponse<String> response = call("/api/game/results", "POST", Map.of(
            "levelId", 2, "circuit", circuit(true), "hintsUsed", 0, "timeSec", 12, "submissionId", "blocked-level-result"
        ), register());

        assertEquals(409, response.statusCode());
    }

    private String register() throws Exception {
        String username = "qa" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
        when(verificationMailer.isConfigured()).thenReturn(false);
        HttpResponse<String> response = call("/api/auth/register", "POST", Map.of(
            "username", username, "displayName", "QA Integration", "password", "temporary-qa-password",
            "email", username + "@example.test", "language", "de"
        ), null);
        assertEquals(201, response.statusCode());
        assertFalse(body(response).containsKey("token"));
        mongo.updateFirst(Query.query(Criteria.where("username").is(username)), new Update().set("emailVerifiedAt", Instant.now()), "users");
        HttpResponse<String> login = call("/api/auth/login", "POST", Map.of("username", username, "password", "temporary-qa-password"), null);
        assertEquals(200, login.statusCode());
        return (String) body(login).get("token");
    }

    private HttpResponse<String> call(String path, String method, Map<String, Object> body, String token) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
            .header("Content-Type", "application/json");
        if (token != null) request.header("Authorization", "Bearer " + token);
        HttpRequest.BodyPublisher publisher = body == null ? HttpRequest.BodyPublishers.noBody()
            : HttpRequest.BodyPublishers.ofString(jsonMapper.writeValueAsString(body));
        return client.send(request.method(method, publisher).build(), HttpResponse.BodyHandlers.ofString());
    }

    private Map<String, Object> body(HttpResponse<String> response) throws Exception {
        return jsonMapper.readValue(response.body(), new TypeReference<>() {});
    }

    private List<Map<String, Object>> array(HttpResponse<String> response) throws Exception {
        return jsonMapper.readValue(response.body(), new TypeReference<>() {});
    }

    private static Map<String, Object> circuit(boolean connected) {
        return Map.of(
            "components", List.of(
                Map.of("id", "source", "type", "battery", "x", 100, "y", 100, "rotation", 0, "params", Map.of("voltage", 9)),
                Map.of("id", "load", "type", "bulb", "x", 300, "y", 100, "rotation", 0, "params", Map.of("resistance", 100))
            ),
            "wires", connected ? List.of(
                Map.of("id", "wire-positive", "from", "source:p", "to", "load:p"),
                Map.of("id", "wire-return", "from", "load:n", "to", "source:n")
            ) : List.of()
        );
    }

    private record LevelFieldProbe(@Id Integer id, String customMarker) {
    }

}