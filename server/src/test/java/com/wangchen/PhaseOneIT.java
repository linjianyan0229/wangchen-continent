package com.wangchen;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/** Real HTTP + PostgreSQL tests. Never point this class at a non-test database. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "wangchen.auth.first-user-gm=false",
        "wangchen.auth.enforce-single-account-per-ip=false",
        "sa-token.is-concurrent=false",
        "sa-token.is-share=false"
})
@Execution(ExecutionMode.SAME_THREAD)
@ResourceLock("wangchen_test_database")
class PhaseOneIT {
    private static final String DEFAULT_DATABASE_URL =
            "jdbc:postgresql://127.0.0.1:55432/wangchen_test";
    private static final List<String> BUSINESS_TABLES = List.of(
            "users", "players", "player_items", "player_region_progress",
            "player_skills", "chat_messages", "economy_logs", "mails", "market_listings",
            "sects", "sect_members", "sect_applications", "alchemy_exams", "moderation_logs",
            "tribulation_logs", "player_elixir_usage", "fallen_cultivators", "fallen_tributes");
    private static final Map<String, Integer> STARTING_ITEMS = Map.of(
            "elixir_hp_small", 5, "elixir_mp_small", 3, "elixir_breakthrough", 1);

    @Autowired
    private TestRestTemplate http;

    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        String url = environmentOrDefault("TEST_DATABASE_URL", DEFAULT_DATABASE_URL);
        requireTestDatabaseUrl(url); // Runs before Spring creates a pool or Flyway migrates.
        String username = environmentOrDefault("TEST_DATABASE_USERNAME", "wangchen");
        String password = System.getenv("TEST_DATABASE_PASSWORD");
        if (password == null || password.isBlank()) {
            throw new IllegalStateException("TEST_DATABASE_PASSWORD is required; no password is embedded in tests");
        }
        properties.add("spring.datasource.url", () -> url);
        properties.add("spring.datasource.username", () -> username);
        properties.add("spring.datasource.password", () -> password);
        // Override independently configured Flyway credentials as well.
        properties.add("spring.flyway.url", () -> url);
        properties.add("spring.flyway.user", () -> username);
        properties.add("spring.flyway.password", () -> password);
        properties.add("spring.flyway.default-schema", () -> "public");
        properties.add("spring.flyway.schemas", () -> "public");
        properties.add("spring.flyway.clean-disabled", () -> "true");
    }

    @BeforeEach
    void resetOnlyTheVerifiedTestDatabase() {
        // Verify the actual connection, then TRUNCATE on that very connection.
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            requireTestDatabaseUrl(connection.getMetaData().getURL());
            try (Statement statement = connection.createStatement()) {
                try (ResultSet rows = statement.executeQuery("SELECT current_database()")) {
                    if (!rows.next() || !rows.getString(1).matches("[A-Za-z0-9_]+_test")) {
                        throw new IllegalStateException("Refusing TRUNCATE: actual database name must end with _test");
                    }
                }
                statement.execute("""
                        TRUNCATE TABLE public.market_listings, public.moderation_logs, public.economy_logs, public.chat_messages,
                            public.player_skills, public.player_region_progress,
                            public.player_items, public.players, public.users
                        RESTART IDENTITY CASCADE
                        """);
            }
            return null;
        });
    }

    @Test
    void flywaySwaggerOpenApiAndVersionedBundleAreAvailable() {
        List<String> tables = jdbc.queryForList("""
                SELECT table_name FROM information_schema.tables
                WHERE table_schema = 'public' AND table_type = 'BASE TABLE'
                """, String.class);
        List<String> expected = new ArrayList<>(BUSINESS_TABLES);
        expected.add("flyway_schema_history");
        assertThat(tables).containsExactlyInAnyOrderElementsOf(expected);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM public.flyway_schema_history
                WHERE version = '1' AND success = TRUE
                """, Long.class)).isEqualTo(1L);

        // /swagger-ui.html redirects to this actual HTML resource.
        ResponseEntity<String> alias = http.getForEntity("/swagger-ui.html", String.class);
        assertThat(alias.getStatusCode().is2xxSuccessful() || alias.getStatusCode().is3xxRedirection())
                .as("Swagger entry point must be served or redirect to its UI").isTrue();
        ResponseEntity<String> swagger = http.getForEntity("/swagger-ui/index.html", String.class);
        assertThat(swagger.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(swagger.getBody()).containsIgnoringCase("swagger");

        JsonNode openApi = expectJson(http.getForEntity("/v3/api-docs", JsonNode.class), HttpStatus.OK);
        assertThat(openApi.path("openapi").asText()).startsWith("3.");
        JsonNode paths = openApi.path("paths");
        for (String path : List.of("/api/auth/register", "/api/auth/login", "/api/auth/logout",
                "/api/player/create", "/api/player/me", "/api/game-data/bundle")) {
            assertThat(paths.has(path)).as("OpenAPI documents %s", path).isTrue();
        }

        ResponseEntity<JsonNode> response = get("/api/game-data/bundle", null);
        JsonNode bundle = success(response);
        String version = bundle.path("versionHash").asText();
        assertThat(version).matches("[0-9a-f]{64}");
        assertThat(response.getHeaders().getETag()).isEqualTo("\"" + version + "\"");
        assertThat(success(get("/api/game-data/bundle", null)).path("versionHash").asText()).isEqualTo(version);
        for (String name : List.of("realms", "regions", "skills", "items", "monsters", "events", "npcs", "storyLines")) {
            assertThat(bundle.path(name).isArray()).as("bundle.%s is an array", name).isTrue();
            assertThat(bundle.path(name).size()).isPositive();
        }
        assertThat(bundle.path("realms").size()).isGreaterThanOrEqualTo(7);
        assertThat(bundle.path("events").size()).isGreaterThanOrEqualTo(12);
    }

    @Test
    void corsPreflightAllowsTrustedOriginWithoutTokenAndRejectsUntrustedOrigin() {
        HttpHeaders headers = new HttpHeaders();
        headers.setOrigin("http://localhost:5173");
        headers.setAccessControlRequestMethod(HttpMethod.GET);
        headers.setAccessControlRequestHeaders(List.of("satoken"));

        ResponseEntity<String> allowed = http.exchange("/api/player/me", HttpMethod.OPTIONS,
                new HttpEntity<>(headers), String.class);
        assertThat(allowed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(allowed.getHeaders().getAccessControlAllowOrigin()).isEqualTo("http://localhost:5173");
        assertThat(allowed.getHeaders().getAccessControlAllowMethods()).contains(HttpMethod.GET);
        assertThat(allowed.getHeaders().getAccessControlAllowHeaders()).contains("satoken");

        headers.setOrigin("https://untrusted.example");
        ResponseEntity<String> rejected = http.exchange("/api/player/me", HttpMethod.OPTIONS,
                new HttpEntity<>(headers), String.class);
        assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(rejected.getHeaders().getAccessControlAllowOrigin()).isNull();
    }

    @Test
    void registrationLoginAndMissingRoleHaveCorrectHttpStatuses() {
        Account account = account("register");
        expectJson(post("/api/auth/register", credentials(account.username(), "short"), null), HttpStatus.BAD_REQUEST);
        expectJson(post("/api/auth/register", credentials("ab", account.password()), null), HttpStatus.BAD_REQUEST);
        expectJson(post("/api/auth/register", credentials(account.username(), "界".repeat(25)), null), HttpStatus.BAD_REQUEST);
        assertThat(count("users")).isZero();

        JsonNode registered = register(account);
        expectJson(post("/api/auth/register", credentials(account), null), HttpStatus.CONFLICT);
        assertThat(count("users")).isEqualTo(1L);
        expectJson(post("/api/auth/login", credentials(account.username(), "Incorrect-password-8"), null), HttpStatus.UNAUTHORIZED);
        Session session = login(account, false);
        assertThat(session.userId()).isEqualTo(registered.path("userId").asLong());
        expectJson(get("/api/player/me", null), HttpStatus.UNAUTHORIZED);
        expectJson(get("/api/player/me", session), HttpStatus.NOT_FOUND);
        assertThat(count("players")).isZero();
    }

    @Test
    void roleCreationIsAtomicAndStartingGiftsAreGrantedExactlyOnce() {
        Account account = account("create");
        register(account);
        Session session = login(account, false);
        expectJson(post("/api/player/create", Map.of("daoName", daoName(),
                "avatarCode", "invalid_avatar"), session), HttpStatus.BAD_REQUEST);
        assertNoPlayerResources();

        String name = daoName();
        JsonNode created = create(session, name);
        long playerId = created.path("id").asLong();
        assertSnapshot(success(get("/api/player/me", session)), session.userId(), playerId, name);
        assertThat(created.path("metNpcs").isObject()).isTrue();
        assertThat(created.path("storyFlags").isObject()).isTrue();
        jdbc.update("""
                UPDATE players SET flags=flags || '{"storyFlags":{"story_sword_1":true},"metNpcs":{"npc_sword_vagrant":2}}'::jsonb
                WHERE id=?
                """, playerId);
        JsonNode me = success(get("/api/player/me", session));
        assertThat(me.at("/storyFlags/story_sword_1").asBoolean()).isTrue();
        assertThat(me.at("/metNpcs/npc_sword_vagrant").asInt()).isEqualTo(2);
        assertThat(me.has("flags")).isFalse();
        assertStartingResources(playerId);

        expectJson(post("/api/player/create", createRequest(daoName()), session), HttpStatus.CONFLICT);
        assertThat(count("players")).isEqualTo(1L);
        assertStartingResources(playerId);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM public.economy_logs WHERE player_id = ?",
                Long.class, playerId)).isEqualTo(1L);
    }

    @Test
    void anotherAccountCannotSelectOrCreateOverTheFirstAccountsRole() {
        Account first = account("owner");
        register(first);
        Session firstSession = login(first, false);
        String firstName = daoName();
        long firstPlayerId = create(firstSession, firstName).path("id").asLong();

        Account second = account("other");
        register(second);
        Session secondSession = login(second, false);
        expectJson(get("/api/player/me?playerId=" + firstPlayerId + "&userId=" + firstSession.userId(),
                secondSession), HttpStatus.NOT_FOUND);
        expectJson(post("/api/player/create", createRequest(firstName), secondSession), HttpStatus.CONFLICT);
        assertThat(count("players")).isEqualTo(1L);
        assertStartingResources(firstPlayerId);

        String secondName = daoName();
        long secondPlayerId = create(secondSession, secondName).path("id").asLong();
        assertThat(secondPlayerId).isNotEqualTo(firstPlayerId);
        JsonNode secondSnapshot = success(get("/api/player/me?playerId=" + firstPlayerId
                + "&userId=" + firstSession.userId(), secondSession));
        assertSnapshot(secondSnapshot, secondSession.userId(), secondPlayerId, secondName);
        assertSnapshot(success(get("/api/player/me", firstSession)), firstSession.userId(), firstPlayerId, firstName);
        assertStartingResources(firstPlayerId);
        assertStartingResources(secondPlayerId);
    }

    @Test
    void replacementLoginAndLogoutInvalidateTokens() {
        Account account = account("session");
        register(account);
        Session first = login(account, false);
        String name = daoName();
        long playerId = create(first, name).path("id").asLong();
        Session replacement = login(account, true);
        assertThat(replacement.token()).isNotEqualTo(first.token());
        expectJson(get("/api/player/me", first), HttpStatus.UNAUTHORIZED);
        assertSnapshot(success(get("/api/player/me", replacement)), replacement.userId(), playerId, name);
        success(post("/api/auth/logout", null, replacement));
        expectJson(get("/api/player/me", replacement), HttpStatus.UNAUTHORIZED);
        expectJson(post("/api/auth/logout", null, replacement), HttpStatus.UNAUTHORIZED);
    }

    @Test
    void concurrentCreationForOneAccountHasOneWinnerAndOneSetOfGifts() throws Exception {
        Account account = account("race");
        register(account);
        Session session = login(account, false);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        List<Future<ResponseEntity<JsonNode>>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < 2; i++) {
                String name = daoName();
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Concurrent creation start timed out");
                    }
                    return post("/api/player/create", createRequest(name), session);
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<ResponseEntity<JsonNode>> responses = new ArrayList<>();
            for (Future<ResponseEntity<JsonNode>> future : futures) {
                responses.add(future.get(30, TimeUnit.SECONDS));
            }
            assertThat(responses.stream().map(r -> r.getStatusCode().value()).toList())
                    .containsExactlyInAnyOrder(200, 409);
            long playerId = success(get("/api/player/me", session)).path("id").asLong();
            assertThat(count("players")).isEqualTo(1L);
            assertStartingResources(playerId);
            assertThat(count("economy_logs")).isEqualTo(1L);
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    private void assertSnapshot(JsonNode snapshot, long userId, long playerId, String name) {
        assertThat(snapshot.path("id").asLong()).isEqualTo(playerId);
        assertThat(snapshot.path("userId").asLong()).isEqualTo(userId);
        assertThat(snapshot.path("daoName").asText()).isEqualTo(name);
        assertThat(snapshot.path("avatarCode").asText()).isEqualTo("actor_cultivator_cyan");
        assertThat(snapshot.path("realmCode").asText()).isEqualTo("LIANQI_1");
        assertThat(snapshot.path("realmOrder").asInt()).isEqualTo(1);
        assertThat(snapshot.path("spiritRoot").asText()).isNotBlank();
        assertThat(snapshot.path("hp").asInt()).isEqualTo(snapshot.path("maxHp").asInt());
        assertThat(snapshot.path("mp").asInt()).isEqualTo(snapshot.path("maxMp").asInt());
        JsonNode items = snapshot.path("items");
        assertThat(items.size()).isEqualTo(3);
        Map<String, Integer> quantities = new java.util.HashMap<>();
        for (JsonNode item : items) {
            assertThat(item.path("playerId").asLong()).isEqualTo(playerId);
            quantities.put(item.path("itemCode").asText(), item.path("quantity").asInt());
        }
        assertThat(quantities).containsExactlyInAnyOrderEntriesOf(STARTING_ITEMS);
        JsonNode skills = snapshot.path("skills");
        assertThat(skills.size()).isEqualTo(3);
        List<String> codes = new ArrayList<>();
        for (JsonNode skill : skills) {
            assertThat(skill.path("playerId").asLong()).isEqualTo(playerId);
            codes.add(skill.path("skillCode").asText());
        }
        assertThat(codes).containsExactlyInAnyOrder("cult_basic_breath", "skill_sword_qi", "skill_qi_shield");
        JsonNode regions = snapshot.path("unlockedRegions");
        assertThat(regions.size()).isEqualTo(1);
        assertThat(regions.get(0).path("code").asText()).isEqualTo("wild_bluestone");
        assertThat(regions.get(0).path("unlocked").asBoolean()).isTrue();
    }

    private void assertNoPlayerResources() {
        for (String table : List.of("players", "player_items", "player_skills", "player_region_progress", "economy_logs")) {
            assertThat(count(table)).as("%s remains empty", table).isZero();
        }
    }

    private void assertStartingResources(long playerId) {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM public.player_items WHERE player_id = ?",
                Long.class, playerId)).isEqualTo(3L);
        assertThat(jdbc.queryForObject("SELECT SUM(quantity) FROM public.player_items WHERE player_id = ?",
                Long.class, playerId)).isEqualTo(9L);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM public.player_skills WHERE player_id = ?",
                Long.class, playerId)).isEqualTo(3L);
        assertThat(jdbc.queryForList("SELECT region_code FROM public.player_region_progress WHERE player_id = ?",
                String.class, playerId)).containsExactly("wild_bluestone");
    }

    private long count(String table) {
        if (!BUSINESS_TABLES.contains(table)) throw new IllegalArgumentException("Unknown business table");
        return jdbc.queryForObject("SELECT COUNT(*) FROM public." + table, Long.class);
    }

    private JsonNode register(Account account) {
        return success(post("/api/auth/register", credentials(account), null));
    }

    private Session login(Account account, boolean hasPlayer) {
        JsonNode data = success(post("/api/auth/login", credentials(account), null));
        assertThat(data.path("hasPlayer").isBoolean()).isTrue();
        assertThat(data.path("hasPlayer").asBoolean()).isEqualTo(hasPlayer);
        assertThat(data.path("tokenValue").asText()).isNotBlank();
        assertThat(data.path("tokenName").asText()).isNotBlank();
        return new Session(data.path("userId").asLong(), data.path("tokenName").asText(),
                data.path("tokenValue").asText());
    }

    private JsonNode create(Session session, String name) {
        return success(post("/api/player/create", createRequest(name), session));
    }

    private ResponseEntity<JsonNode> get(String path, Session session) {
        return http.exchange(path, HttpMethod.GET, new HttpEntity<>(headers(session)), JsonNode.class);
    }

    private ResponseEntity<JsonNode> post(String path, Object body, Session session) {
        return http.exchange(path, HttpMethod.POST, new HttpEntity<>(body, headers(session)), JsonNode.class);
    }

    private static HttpHeaders headers(Session session) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (session != null) headers.set(session.tokenName(), session.token());
        return headers;
    }

    private static JsonNode success(ResponseEntity<JsonNode> response) {
        JsonNode body = expectJson(response, HttpStatus.OK);
        assertThat(body.path("code").asInt(-1)).isZero();
        return body.path("data");
    }

    private static JsonNode expectJson(ResponseEntity<JsonNode> response, HttpStatus status) {
        // Do not include bodies in assertion descriptions: login bodies contain tokens.
        assertThat(response.getStatusCode()).isEqualTo(status);
        assertThat(response.getBody()).isNotNull();
        if (status.isError()) {
            assertThat(response.getBody().path("code").asInt()).isNotZero();
            assertThat(response.getBody().path("data").isNull()).isTrue();
        }
        return response.getBody();
    }

    private static Map<String, String> createRequest(String name) {
        return Map.of("daoName", name, "avatarCode", "actor_cultivator_cyan");
    }

    @Test
    void phaseTwoRealHttpFlowUsesItemsBreaksThroughUnlocksAndChangesCultivation() {
        Account account = account("phase2"); register(account);
        Session session = login(account,false);
        JsonNode player = create(session,daoName()); long playerId = player.path("id").asLong();
        expectJson(post("/api/gm/grant",Map.of("playerId",playerId,"exp",1000),session),HttpStatus.FORBIDDEN);
        // Only the disposable guarded test database is modified to create a GM fixture.
        jdbc.update("UPDATE users SET role='GM' WHERE id=?",session.userId());
        success(post("/api/gm/grant",Map.of("playerId",playerId,"exp",1000,"itemCode","elixir_breakthrough","quantity",3),session));
        for (String code : List.of("equip_jade_sword","equip_bronze_mirror","book_thunder_skill","book_azure_cultivation"))
            success(post("/api/gm/grant",Map.of("playerId",playerId,"itemCode",code,"quantity",1),session));
        player=success(get("/api/player/me",session));
        assertThat(player.has("flags")).isFalse();
        assertThat(player.path("idleExpPerSec").decimalValue()).isEqualByComparingTo("0.126");
        long thunder = itemId(player,"book_thunder_skill");
        expectJson(post("/api/item/use",Map.of("itemId",thunder),session),HttpStatus.FORBIDDEN);
        jdbc.update("UPDATE players SET spirit_root='THUNDER',max_mp=80,atk=14,def=8,spd=12,hp=20,mp=5 WHERE id=?",playerId);
        success(post("/api/items/"+itemId(player,"elixir_hp_small")+"/use",Map.of(),session));
        success(post("/api/items/"+itemId(player,"elixir_mp_small")+"/use",Map.of(),session));
        long sword=itemId(player,"equip_jade_sword");
        success(post("/api/items/"+sword+"/equip",Map.of(),session));
        player=success(get("/api/player/me",session));
        assertThat(player.path("hp").asInt()).isEqualTo(104);
        assertThat(player.path("mp").asInt()).isEqualTo(56);
        JsonNode first=success(post("/api/player/breakthrough",Map.of("pillCount",1),session));
        assertThat(first.path("success").asBoolean()).isTrue();
        assertThat(first.path("player").path("realmOrder").asInt()).isEqualTo(2);
        JsonNode second=success(post("/api/player/breakthrough",Map.of("pillCount",1),session));
        assertThat(second.path("success").asBoolean()).isTrue();
        assertThat(second.path("player").path("exp").asLong()).isEqualTo(580);
        assertThat(second.path("unlockedRegions").get(0).path("code").asText()).isEqualTo("mist_bamboo");
        JsonNode regionState=success(get("/api/explore/regions",session));
        for(JsonNode region:regionState.path("regions"))
            if("mist_bamboo".equals(region.path("code").asText())) assertThat(region.path("unlocked").asBoolean()).isTrue();
        player=success(get("/api/player/me",session));
        success(post("/api/item/use",Map.of("itemId",itemId(player,"book_azure_cultivation")),session));
        success(post("/api/item/use",Map.of("itemId",thunder),session));
        success(post("/api/skills/main",Map.of("skillCode","cult_azure_cloud"),session));
        success(post("/api/skills/equip-slot",Map.of("skillCode","skill_thunder","slot",4),session));
        player=success(get("/api/player/me",session));
        assertThat(player.path("maxMp").asInt()).isEqualTo(160);
        assertThat(player.path("mp").asInt()).isEqualTo(140);
        assertThat(player.path("idleExpPerSec").decimalValue()).isEqualByComparingTo("0.1344");
        assertThat(success(get("/api/items",session)).isArray()).isTrue();
        assertThat(success(get("/api/skills",session)).isArray()).isTrue();
        success(post("/api/items/unequip/WEAPON",Map.of(),session));
        assertThat(success(get("/api/player/me",session)).path("atk").asInt()).isEqualTo(26);
        assertThat(success(post("/api/gm/reload-data",Map.of(),session)).path("versionHash").asText()).hasSize(64);
        jdbc.update("UPDATE users SET role='PLAYER' WHERE id=?",session.userId());
        expectJson(post("/api/gm/reload-data",Map.of(),session),HttpStatus.FORBIDDEN);
    }

    private static long itemId(JsonNode player,String code) {
        for(JsonNode item:player.path("items")) if(code.equals(item.path("itemCode").asText())) return item.path("id").asLong();
        throw new AssertionError("Missing expected fixture item "+code);
    }

    private static Map<String, String> credentials(Account account) {
        return credentials(account.username(), account.password());
    }

    private static Map<String, String> credentials(String username, String password) {
        return Map.of("username", username, "password", password);
    }

    private static Account account(String prefix) {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        return new Account("it_" + prefix + "_" + suffix.substring(0, 12), "Test-" + suffix);
    }

    private static String daoName() {
        return "it" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }

    private static String environmentOrDefault(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static void requireTestDatabaseUrl(String url) {
        if (url == null || !url.startsWith("jdbc:postgresql://")) {
            throw new IllegalStateException("Refusing database access: an explicit PostgreSQL _test JDBC URL is required");
        }
        final URI target;
        try {
            target = URI.create(url.substring("jdbc:".length()));
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("Refusing database access: malformed test JDBC URL");
        }
        if (target.getHost() == null || target.getRawUserInfo() != null || target.getRawFragment() != null
                || target.getRawPath() == null || !target.getRawPath().matches("/[A-Za-z0-9_]+_test")) {
            throw new IllegalStateException("Refusing database access: database name must end with _test");
        }
    }

    private record Account(String username, String password) { }
    private record Session(long userId, String tokenName, String token) { }
}
