package com.wangchen;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.chat.ChatService;
import com.wangchen.common.ApiResponse;
import com.wangchen.common.BusinessException;
import com.wangchen.raid.SecretRaidManager;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
            "tribulation_logs", "player_elixir_usage", "fallen_cultivators", "fallen_tributes",
            "secret_teams", "secret_team_members", "secret_team_invites", "secret_raid_logs",
            "sect_shop_purchases", "sect_weekly_bosses", "sect_boss_attempts", "item_forge_logs",
            "tower_progress", "tower_challenge_logs", "duel_logs", "sect_daily_sermons", "linyan_once",
            "solo_dungeon_progress", "solo_dungeon_logs");
    private static final Map<String, Integer> STARTING_ITEMS = Map.of(
            "elixir_hp_small", 5, "elixir_mp_small", 3, "elixir_breakthrough", 1);

    @Autowired
    private TestRestTemplate http;

    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        databaseProperties(properties, "public");
    }

    static void databaseProperties(DynamicPropertyRegistry properties, String schema) {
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
        properties.add("spring.datasource.hikari.schema", () -> schema);
        properties.add("spring.flyway.default-schema", () -> schema);
        properties.add("spring.flyway.schemas", () -> schema);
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
                            public.secret_raid_logs, public.player_skills, public.player_region_progress,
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
        assertThat(jdbc.queryForList("""
                SELECT version FROM public.flyway_schema_history
                WHERE version IN ('1', '10', '11', '12', '13', '14', '15', '16') AND success = TRUE
                """, String.class)).containsExactlyInAnyOrder("1", "10", "11", "12", "13", "14", "15", "16");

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
        paths.fields().forEachRemaining(path -> path.getValue().fields().forEachRemaining(method -> {
            String operation = method.getKey() + " " + path.getKey();
            JsonNode content = method.getValue().at("/responses/200/content");
            assertThat(content.size()).as(operation).isPositive();
            content.forEach(media -> {
                JsonNode schema = media.path("schema");
                if (schema.has("$ref")) schema = openApi.at(schema.path("$ref").asText().substring(1));
                assertThat(schema.at("/properties/aiNotice/type").asText()).as(operation).isEqualTo("string");
                assertThat(schema.at("/properties/aiNotice/readOnly").asBoolean()).as(operation).isTrue();
            });
        }));
        for (String path : List.of("/api/auth/register", "/api/auth/login", "/api/auth/logout",
                "/api/auth/linyan/push", "/api/auth/linyan/login", "/api/admin/users", "/api/admin/ads", "/api/admin/items",
                "/api/player/create", "/api/player/me", "/api/game-data/bundle", "/api/tower/status",
                "/api/tower/challenge", "/api/tower/logs", "/api/duel/challenge", "/api/duel/logs", "/api/sect/sermon",
                "/api/solo-dungeons", "/api/solo-dungeons/{code}/challenge", "/api/solo-dungeons/{code}/sweep",
                "/api/solo-dungeons/{code}/unlock-extra", "/api/solo-dungeons/logs")) {
            assertThat(paths.has(path)).as("OpenAPI documents %s", path).isTrue();
        }

        ResponseEntity<JsonNode> response = get("/api/game-data/bundle", null);
        JsonNode bundle = success(response);
        String version = bundle.path("versionHash").asText();
        assertThat(version).matches("[0-9a-f]{64}");
        assertThat(response.getHeaders().getETag()).isEqualTo("\"" + version + "\"");
        HttpHeaders cached = new HttpHeaders();
        cached.setIfNoneMatch(response.getHeaders().getETag());
        var unmodified = http.exchange("/api/game-data/bundle", HttpMethod.GET, new HttpEntity<>(cached), String.class);
        assertThat(unmodified.getStatusCode()).isEqualTo(HttpStatus.NOT_MODIFIED);
        assertThat(unmodified.getBody()).isNull();
        assertThat(success(get("/api/game-data/bundle", null)).path("versionHash").asText()).isEqualTo(version);
        for (String name : List.of("realms", "regions", "skills", "items", "monsters", "events", "npcs", "storyLines", "bosses")) {
            assertThat(bundle.path(name).isArray()).as("bundle.%s is an array", name).isTrue();
            assertThat(bundle.path(name).size()).isPositive();
        }
        assertThat(bundle.path("realms").size()).isEqualTo(24);
        assertThat(bundle.path("soloDungeons").size()).isEqualTo(8);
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
        assertThat(body.path("aiNotice").asText()).isEqualTo(ApiResponse.ok(null).aiNotice());
        return body.path("data");
    }

    private static JsonNode expectJson(ResponseEntity<JsonNode> response, HttpStatus status) {
        // Do not include bodies in assertion descriptions: login bodies contain tokens.
        assertThat(response.getStatusCode()).isEqualTo(status);
        assertThat(response.getBody()).isNotNull();
        if (status.isError()) {
            assertThat(response.getBody().path("code").asInt()).isNotZero();
            assertThat(response.getBody().path("aiNotice").asText()).isEqualTo(ApiResponse.ok(null).aiNotice());
            assertThat(response.getBody().path("data").isNull()).isTrue();
        }
        return response.getBody();
    }

    private static Map<String, String> createRequest(String name) {
        return Map.of("daoName", name, "avatarCode", "actor_cultivator_cyan");
    }

    @Test
    void adminRequiresFreshStandaloneLoginAndIsIsolatedFromPlayersAndGm() {
        Account account = account("admin");
        assertThat(register(account).path("role").asText()).isEqualTo("PLAYER");
        Session player = login(account, false);
        expectJson(get("/api/admin/users", null), HttpStatus.UNAUTHORIZED);
        for (String role : List.of("PLAYER", "GM")) {
            jdbc.update("UPDATE users SET role=? WHERE id=?", role, player.userId());
            Session ordinary = login(account, false);
            expectJson(get("/api/admin/users", ordinary), HttpStatus.FORBIDDEN);
            expectJson(get("/api/admin/items", ordinary), HttpStatus.FORBIDDEN);
            expectJson(post("/api/admin/ads", Map.of("content", "不应送达"), ordinary), HttpStatus.FORBIDDEN);
            jdbc.update("UPDATE users SET role='ADMIN' WHERE id=?", player.userId());
            expectJson(get("/api/admin/users", ordinary), HttpStatus.FORBIDDEN);
        }
        Session admin = login(account, false);
        success(get("/api/admin/users", admin));
        expectJson(get("/api/player/me", admin), HttpStatus.FORBIDDEN);
        expectJson(post("/api/player/create", createRequest(daoName()), admin), HttpStatus.FORBIDDEN);
        for (String op : List.of("grant", "player-sect", "reload", "reload-data")) {
            expectJson(post("/api/gm/" + op, Map.of("playerId", 1), admin), HttpStatus.FORBIDDEN);
        }
        for (String path : List.of("/api/admin/items", "/api/admin/users")) {
            expectJson(post(path, Map.of(), admin), HttpStatus.METHOD_NOT_ALLOWED);
        }
        jdbc.update("UPDATE users SET status=0 WHERE id=?", admin.userId());
        expectJson(get("/api/admin/items", admin), HttpStatus.FORBIDDEN);
        expectJson(post("/api/admin/ads", Map.of("content", "已停用"), admin), HttpStatus.FORBIDDEN);
        jdbc.update("UPDATE users SET status=1, role='GM' WHERE id=?", admin.userId());
        expectJson(get("/api/admin/users", admin), HttpStatus.FORBIDDEN);
        expectJson(post("/api/gm/reload", Map.of(), admin), HttpStatus.FORBIDDEN);
        success(post("/api/auth/logout", Map.of(), admin));
        assertThat(count("players")).isZero();
        assertThat(count("chat_messages")).isZero();
    }

    private Session adminSession() {
        Account account = account("operator");
        long uid = register(account).path("userId").asLong();
        jdbc.update("UPDATE users SET role='ADMIN' WHERE id=?", uid);
        return login(account, false);
    }

    @Test
    void adminDirectoryIncludesAccountsWithoutPlayersAndOnlyProjectsPublicFields() {
        Session admin = adminSession();
        Account account = account("reader");
        register(account);
        Session player = login(account, false);
        String name = daoName();
        create(player, name);
        jdbc.update("UPDATE users SET status=0 WHERE id=?", player.userId());
        jdbc.update("""
                INSERT INTO users (username, password_hash, linyan_game_id, linyan_open_id)
                VALUES ('opaque', '!', 'star-wangcheng', 'private-identity')
                """);
        var first = get("/api/admin/users?size=2", admin);
        assertThat(first.getHeaders().getCacheControl()).contains("no-store");
        JsonNode page = success(first);
        assertThat(page.path("total").asInt()).isEqualTo(3);
        assertThat(page.path("users").size()).isEqualTo(2);
        assertThat(page.path("users").get(0).path("account").asText()).isEqualTo("平台用户");
        JsonNode user = page.path("users").get(1);
        assertThat(user.properties()).extracting(Map.Entry::getKey)
                .containsExactlyInAnyOrder("uid", "account", "role", "enabled", "createdAt", "daoName", "realm");
        assertThat(user.path("account").asText()).isEqualTo(account.username());
        assertThat(user.path("enabled").asBoolean()).isFalse();
        assertThat(user.path("realm").asText()).isNotBlank();
        JsonNode second = success(get("/api/admin/users?page=2&size=2", admin)).path("users");
        assertThat(second.size()).isOne();
        assertThat(second.get(0).path("role").asText()).isEqualTo("ADMIN");
        assertThat(second.get(0).path("daoName").isNull()).isTrue();
        for (String q : List.of(name, "reader", Long.toString(player.userId()))) {
            JsonNode filtered = success(get("/api/admin/users?q=" + q, admin));
            assertThat(filtered.path("users").get(0)).isEqualTo(user);
        }
        assertThat(success(get("/api/admin/users?q=opaque", admin)).path("total").asInt()).isZero();
        for (String invalid : List.of("size=101", "page=0", "size=-1", "q=" + "a".repeat(65))) {
            expectJson(get("/api/admin/users?" + invalid, admin), HttpStatus.BAD_REQUEST);
        }
        JsonNode items = success(get("/api/admin/items", admin));
        assertThat(items).hasSize(252).isEqualTo(success(get("/api/game-data/bundle", null)).path("items"));
    }

    @Test
    void adminAdIsModeratedStoredAndReadableAsPlainTextInSystemHistory() {
        Session admin = adminSession();
        Account account = account("viewer");
        register(account);
        Session player = login(account, false);
        create(player, daoName());
        long before = count("chat_messages");
        for (String invalid : List.of("　", "a".repeat(201), "a\nb", "扫码", "https://example.com")) {
            expectJson(post("/api/admin/ads", Map.of("content", invalid), admin), HttpStatus.BAD_REQUEST);
        }
        assertThat(count("chat_messages")).isEqualTo(before);
        String text = "  <b>山海集市开启</b>  ";
        JsonNode ad = success(post("/api/admin/ads", Map.of("content", text), admin));
        assertThat(ad.path("content").asText()).isEqualTo("【广告】" + text.strip());
        assertThat(ad.path("channel").asText()).isEqualTo("SYSTEM");
        assertThat(ad.path("senderId").isNull()).isTrue();
        JsonNode history = success(get("/api/chat/history?channel=SYSTEM&limit=1", player));
        assertThat(history.get(0).path("id")).isEqualTo(ad.path("id"));
        assertThat(history.get(0).path("content")).isEqualTo(ad.path("content"));
        success(post("/api/admin/ads", Map.of("content", "🌿".repeat(200)), admin));
    }

    @Test
    void upgradingIncenseCreditsElapsedTimeAtTheOldRate() {
        var account = account("incense");
        register(account);
        var session = login(account, false);
        long id = create(session, daoName()).path("id").asLong();
        long high = jdbc.queryForObject("""
                INSERT INTO player_items(player_id,item_code,category,quantity)
                VALUES (?,'elixir_saint_incense','ELIXIR',1) RETURNING id
                """, Long.class, id);
        jdbc.update("""
                UPDATE players SET realm_order=14, realm_code='HUASHEN_2', exp=0,
                    idle_settled_at=now()-interval '1 hour', exp_buff_started_at=now()-interval '1 hour',
                    exp_buff_until=now()+interval '1 hour', exp_buff_ratio=0.50 WHERE id=?
                """, id);
        var result = success(post("/api/item/use", Map.of("itemId", high), session));
        assertThat(result.path("expBuffRatio").decimalValue()).isEqualByComparingTo("0.8");
        // One hour at the starter rate (0.126/s), still at 50% before the upgrade.
        assertThat(jdbc.queryForObject("SELECT exp FROM players WHERE id=?", Long.class, id)).isBetween(680L, 682L);
        assertThat(jdbc.queryForObject("""
                SELECT extract(epoch from (exp_buff_until-exp_buff_started_at))::int FROM players WHERE id=?
                """, Integer.class, id)).isBetween(14390, 14400);
    }

    @Test
    void phaseTwoRealHttpFlowUsesItemsBreaksThroughUnlocksAndChangesCultivation() {
        Account account = account("phase2"); register(account);
        Session session = login(account,false);
        JsonNode player = create(session,daoName()); long playerId = player.path("id").asLong();
        expectJson(post("/api/gm/grant",Map.of("playerId",playerId,"exp",1000),session),HttpStatus.FORBIDDEN);
        // Only the disposable guarded test database is modified to create a GM fixture.
        jdbc.update("UPDATE users SET role='GM' WHERE id=?",session.userId());
        success(post("/api/gm/grant",Map.of("playerId",playerId,"exp",1000,"spiritStones",10,"itemCode","elixir_breakthrough","quantity",3),session));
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
        assertThat(second.path("player").path("exp").asLong()).isEqualTo(560);
        assertThat(second.path("player").path("spiritStones").asLong()).isZero();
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

    @Test
    void forgeRecalculatesWornGearAndCommitsOnlyConfirmedAffixes() {
        var account = account("forge");
        register(account);
        var session = login(account, false);
        long player = create(session, daoName()).path("id").asLong();
        jdbc.update("UPDATE players SET spirit_root='FIRE', spirit_stones=1000 WHERE id=?", player);
        long id = jdbc.queryForObject("""
                INSERT INTO player_items(player_id,item_code,category) VALUES (?,'equip_sword_box','EQUIP') RETURNING id
                """, Long.class, player);
        var item = Map.of("itemId", id);
        success(post("/api/item/equip", item, session));
        var before = success(get("/api/player/me", session));
        expectJson(post("/api/forge/enhance", item, session), HttpStatus.CONFLICT);
        assertThat(count("item_forge_logs")).isZero();
        jdbc.update("""
                INSERT INTO player_items(player_id,item_code,category,quantity) VALUES
                    (?,'mat_monster_core','MATERIAL',2), (?,'mat_reforge_stone','MATERIAL',2)
                """, player, player);
        var enhanced = success(post("/api/forge/enhance", item, session));
        assertThat(enhanced.path("enhanceLevel").asInt()).isOne();
        assertThat(enhanced.path("spiritStones").asLong()).isEqualTo(940);
        var worn = success(get("/api/player/me", session));
        for (String stat : List.of("atk", "spd")) {
            assertThat(worn.path(stat).asInt()).isEqualTo(before.path(stat).asInt() + 1);
        }
        var preview = success(post("/api/forge/reforge", item, session));
        assertThat(preview.path("affixes")).isEqualTo(enhanced.path("affixes"));
        assertThat(preview.path("pendingAffixes").size()).isOne();
        assertThat(success(get("/api/forge/info", session)).at("/items/0/pendingAffixes"))
                .isEqualTo(preview.path("pendingAffixes"));
        expectJson(post("/api/forge/reforge", item, session), HttpStatus.CONFLICT);
        var confirm = Map.of("itemId", id, "accept", true);
        var saved = success(post("/api/forge/reforge/confirm", confirm, session));
        assertThat(saved.path("affixes")).isEqualTo(preview.path("pendingAffixes"));
        assertThat(saved.path("pendingAffixes").size()).isZero();
        var after = success(get("/api/player/me", session));
        for (String stat : List.of("atk", "spd")) {
            int oldBonus = stat.equals(preview.at("/affixes/0/stat").asText()) ? preview.at("/affixes/0/value").asInt() : 0;
            int newBonus = stat.equals(saved.at("/affixes/0/stat").asText()) ? saved.at("/affixes/0/value").asInt() : 0;
            assertThat(after.path(stat).asInt()).isEqualTo(worn.path(stat).asInt() - oldBonus + newBonus);
        }
        expectJson(post("/api/forge/reforge/confirm", confirm, session), HttpStatus.CONFLICT);
        assertThat(after.path("spiritStones").asLong()).isEqualTo(760);
        assertThat(count("item_forge_logs")).isEqualTo(3);
    }

    @Test
    void sectShopPreservesHonorAndTwoWeeklyBossStrikesShareOneHealthBar() {
        var leader = raider();
        var ally = raider();
        jdbc.update("UPDATE players SET spirit_stones=1000, atk=100 WHERE id IN (?, ?)", leader.id(), ally.id());
        var session = leader.session();
        var sect = success(post("/api/sects", Map.of("name", "青松宗", "joinMode", "OPEN"), session));
        success(post("/api/sects/" + sect.at("/sect/id").asLong() + "/apply", Map.of(), ally.session()));
        success(post("/api/sects/me/checkin", Map.of("type", "STONES"), session));
        String buy = "/api/sects/me/shop/buy";
        expectJson(post(buy, Map.of("goodsCode", "chaos_key"), session), HttpStatus.FORBIDDEN);
        var shop = success(post(buy, Map.of("goodsCode", "reforge_stone"), session));
        assertThat(shop.path("contribution").asLong()).isEqualTo(10);
        assertThat(shop.at("/purchased/reforge_stone").asInt()).isOne();
        assertThat(success(get("/api/sects/me", session)).path("lifetimeContribution").asLong()).isEqualTo(45);
        String boss = "/api/sects/me/weekly-boss";
        int hp = success(get(boss, ally.session())).path("currentHp").asInt();
        assertThat(hp).isEqualTo(12000);
        for (int left : List.of(1, 0)) {
            var result = success(post(boss + "/attack", Map.of(), session));
            assertThat(result.path("attemptsLeft").asInt()).isEqualTo(left);
            assertThat(result.path("battleLog").size()).isEqualTo(5);
            hp -= result.path("lastDamage").asInt();
            assertThat(success(get(boss, ally.session())).path("currentHp").asInt()).isEqualTo(hp);
        }
        expectJson(post(boss + "/attack", Map.of(), session), HttpStatus.CONFLICT);
        assertThat(count("sect_boss_attempts")).isEqualTo(2);
        var me = success(get("/api/sects/me", session));
        assertThat(me.path("contribution").asLong()).isEqualTo(70);
        assertThat(me.path("lifetimeContribution").asLong()).isEqualTo(105);
        assertThat(success(get("/api/player/me", session)).path("stamina").asInt()).isEqualTo(100);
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

    @Autowired private SecretRaidManager raids;
    @Autowired private ChatService chats;
    @Autowired private ObjectMapper mapper;

    private record Raider(Session session, long id) {}

    private Raider raider() {
        Account account = account("raid");
        register(account);
        var session = login(account, false);
        long id = create(session, daoName()).path("id").asLong();
        jdbc.update("""
                UPDATE players SET realm_order=4,realm_code='LIANQI_4',atk=3200,stamina=100,
                  max_stamina=100,stamina_updated_at=now() WHERE id=?
                """, id);
        return new Raider(session, id);
    }

    private JsonNode team(Raider leader) {
        return success(post("/api/team/create", Map.of("title", "结伴寻仙", "regionCode", "secret_sword_tomb",
                "maxMembers", 3, "passcode", "0280"), leader.session()));
    }

    private void join(Raider ally, JsonNode team) {
        success(post("/api/team/join", Map.of("teamCode", team.path("teamCode").asText(), "passcode", "0280"), ally.session()));
    }

    private void ready(Raider p) {
        success(post("/api/team/ready", Map.of("ready", true), p.session()));
    }

    @Test
    void privateRoomMembershipAuthorizesTeamChatAndTransfersLeadership() {
        var leader = raider();
        var ally = raider();
        var guest = raider();
        var team = team(leader);
        assertThat(team.path("teamCode").asText()).hasSize(6);
        assertThat(team.has("passcode")).isFalse();
        assertThat(team.at("/members/0/ready").asBoolean()).isTrue();
        expectJson(post("/api/team/join", Map.of("teamId", team.path("teamId").asLong(), "passcode", "1111"),
                ally.session()), HttpStatus.CONFLICT);
        join(ally, team);
        var message = mapper.createObjectNode().put("channel", "TEAM").put("content", "一起破阵").put("targetId", -1);
        assertThatThrownBy(() -> chats.send(guest.id(), message)).isInstanceOf(BusinessException.class);
        assertThat(chats.send(ally.id(), message).targetId()).isEqualTo(team.path("teamId").asLong());
        assertThatThrownBy(() -> chats.send(ally.id(), message)).hasMessageContaining("频繁");
        String history = "/api/chat/history?channel=TEAM";
        expectJson(get(history, guest.session()), HttpStatus.BAD_REQUEST);
        assertThat(success(get(history, leader.session())).at("/0/content").asText()).isEqualTo("一起破阵");
        join(guest, team);
        jdbc.update("UPDATE players SET muted_until=now()+interval '1 minute' WHERE id=?", guest.id());
        assertThatThrownBy(() -> chats.send(guest.id(), message)).hasMessageContaining("禁言");
        expectJson(post("/api/team/kick", Map.of("targetPlayerId", leader.id()), guest.session()), HttpStatus.CONFLICT);
        success(post("/api/team/leave", Map.of(), leader.session()));
        var mine = success(get("/api/team/lobby", ally.session())).path("myTeam");
        assertThat(mine.path("leaderPlayerId").asLong()).isEqualTo(ally.id());
        assertThat(mine.path("keyBearerPlayerId").asLong()).isEqualTo(ally.id());
        expectJson(get(history, leader.session()), HttpStatus.BAD_REQUEST);
        success(post("/api/team/kick", Map.of("targetPlayerId", guest.id()), ally.session()));
        success(post("/api/team/leave", Map.of(), ally.session()));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM secret_team_members", Integer.class)).isZero();
    }

    @Test
    void raidSlotsRespectExplicitSceneRestrictionsAndLegacyPills() {
        var leader = raider();
        var ally = raider();
        jdbc.update("UPDATE players SET realm_order=12,realm_code='YUANYING_3',hp=50,mp=5 WHERE id=?", leader.id());
        jdbc.update("INSERT INTO player_items(player_id,item_code,category,quantity) VALUES (?,'token_secret_key','TOKEN',1)", leader.id());
        for (String code : List.of("elixir_dual_supreme", "elixir_revive_supreme", "elixir_battle_atk_mid",
                "elixir_battle_def_mid", "elixir_battle_spd_high")) {
            jdbc.update("INSERT INTO player_items(player_id,item_code,category,quantity) VALUES (?,?,'ELIXIR',1)", leader.id(), code);
        }
        join(ally, team(leader));
        ready(ally);
        var snapshot = success(post("/api/team/start", Map.of(), leader.session()));
        var slots = new ArrayList<String>();
        for (var member : snapshot.path("members")) {
            if (member.path("playerId").asLong() == leader.id()) {
                for (var slot : member.path("items")) slots.add(slot.at("/config/code").asText());
            }
        }
        assertThat(slots).contains("elixir_hp_small", "elixir_mp_small", "elixir_dual_supreme", "elixir_revive_supreme")
                .doesNotContain("elixir_battle_atk_mid", "elixir_battle_def_mid", "elixir_battle_spd_high");
        var cmd = mapper.createObjectNode().put("raidId", snapshot.path("raidId").asText()).put("expectedRound", 1);
        raids.action(leader.id(), cmd.deepCopy().put("actionType", "ITEM").put("itemCode", "elixir_dual_supreme"));
        raids.action(ally.id(), cmd.deepCopy().put("actionType", "ATTACK"));
        assertThat(raids.current(leader.id())).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM player_items WHERE player_id=? AND item_code='elixir_dual_supreme'",
                Integer.class, leader.id())).isZero();
    }

    @Test
    void racingLaunchesSpendOnceRecoverOrdersAndGrantEveryPlayerTheirOwnLoot() throws Exception {
        var ally = raider(); // lower id than the leader, who must not be locked first
        var leader = raider();
        join(ally, team(leader));
        String start = "/api/team/start";
        expectJson(post(start, Map.of(), leader.session()), HttpStatus.CONFLICT);
        ready(ally);
        expectJson(post(start, Map.of(), leader.session()), HttpStatus.CONFLICT); // no key: rollback all stamina
        assertThat(jdbc.queryForList("SELECT stamina FROM players", Integer.class)).containsExactly(100, 100);
        jdbc.update("INSERT INTO player_items(player_id,item_code,category,quantity) VALUES (?,'token_secret_key','TOKEN',2)", ally.id());
        success(post("/api/team/key-bearer", Map.of("playerId", ally.id()), leader.session()));
        expectJson(post(start, Map.of(), leader.session()), HttpStatus.CONFLICT);
        ready(ally);
        jdbc.update("UPDATE players SET stamina=4 WHERE id=?", leader.id());
        expectJson(post(start, Map.of(), leader.session()), HttpStatus.CONFLICT);
        jdbc.update("UPDATE players SET stamina=100 WHERE id=?", leader.id());
        var gate = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var calls = new ArrayList<Future<Integer>>();
            for (int i = 0; i < 2; i++) calls.add(pool.submit(() -> {
                gate.await();
                return post(start, Map.of(), leader.session()).getStatusCode().value();
            }));
            gate.countDown();
            assertThat(List.of(calls.getFirst().get(10, TimeUnit.SECONDS), calls.getLast().get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 409);
        }
        assertThat(jdbc.queryForObject("SELECT quantity FROM player_items WHERE item_code='token_secret_key'", Integer.class)).isOne();
        assertThat(jdbc.queryForList("SELECT stamina FROM players", Integer.class)).containsExactly(95, 95);
        expectJson(post("/api/team/leave", Map.of(), ally.session()), HttpStatus.CONFLICT);
        var snapshot = success(get("/api/raid/current", ally.session()));
        var cmd = mapper.createObjectNode().put("raidId", snapshot.path("raidId").asText())
                .put("expectedRound", 1).put("actionType", "ATTACK");
        raids.action(ally.id(), cmd);
        assertThatThrownBy(() -> raids.action(ally.id(), cmd)).isInstanceOf(BusinessException.class);
        assertThat(success(get("/api/raid/current", leader.session())).at("/members/0/actionSubmitted").asBoolean()).isTrue();
        raids.action(leader.id(), cmd);
        assertThat(raids.current(ally.id())).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM player_items WHERE item_code='mat_thunder_wood'", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM player_region_progress WHERE secret_unlocked", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT summary_json->'ranking'->0->>'mvp' FROM secret_raid_logs", String.class)).isEqualTo("true");
        assertThat(success(get("/api/raid/logs", leader.session())).at("/0/rounds").asInt()).isOne();
        assertThatThrownBy(() -> raids.action(leader.id(), cmd)).isInstanceOf(BusinessException.class);
    }

    @Test
    void wipeKeepsCharactersAtTenPercentWithoutConsumingSubstituteDolls() {
        var leader = raider();
        var ally = raider();
        join(ally, team(leader));
        ready(ally);
        jdbc.update("UPDATE players SET hp=1,max_hp=200,atk=1,def=1,vitals_updated_at=now()");
        jdbc.update("INSERT INTO player_items(player_id,item_code,category) VALUES (?,'token_secret_key','TOKEN')", leader.id());
        jdbc.update("INSERT INTO player_items(player_id,item_code,category) VALUES (?,'item_substitute_doll','TOKEN')", ally.id());
        var active = success(post("/api/team/start", Map.of(), leader.session()));
        for (int round = 1; round <= 2; round++) {
            var state = raids.current(leader.id());
            for (var m : state.members()) if (!m.downed()) raids.action(m.playerId(), mapper.createObjectNode()
                    .put("raidId", active.path("raidId").asText()).put("expectedRound", round).put("actionType", "ATTACK"));
        }
        assertThat(jdbc.queryForList("SELECT hp FROM players WHERE flags->>'activeRaidId' IS NULL", Integer.class)).containsExactly(20,20);
        assertThat(jdbc.queryForObject("SELECT outcome FROM secret_raid_logs", String.class)).isEqualTo("DEFEAT");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM player_items WHERE item_code='item_substitute_doll'", Integer.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM player_items WHERE item_code='token_secret_key'", Integer.class)).isZero();
        assertThat(jdbc.queryForList("SELECT stamina FROM players", Integer.class)).containsExactly(95,95);
    }

    private record Account(String username, String password) { }
    private record Session(long userId, String tokenName, String token) { }
}
