package com.wangchen;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.ApiResponse;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.ExpectedCount.manyTimes;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "linyan.slug=star-wangcheng", "linyan.auth-mode=HMAC_SHA256",
        "wangchen.auth.first-user-gm=true", "wangchen.auth.enforce-single-account-per-ip=true",
        "wangchen.auth.trust-forwarded-headers=false"
})
@ResourceLock("wangchen_test_database")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class LinyanIT {
    // A previous suite can already own the loopback registration IP in public.users.
    private static final String SCHEMA = "linyan_test_" + UUID.randomUUID().toString().replace("-", "");
    private static final String GAME = "fixture-" + UUID.randomUUID();
    private static final String KEY = UUID.randomUUID().toString();
    private static final String SECRET = UUID.randomUUID().toString();
    private static final String OPEN = "pg_" + UUID.randomUUID();
    private static final String BASE = "https://auth.sulmate.cn/api/v1/games/";
    private static final String PUSH = "/api/auth/linyan/push";
    private static final String LOGIN = "/api/auth/linyan/login";
    private static final AtomicReference<String> ack = new AtomicReference<>();
    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry props) {
        PhaseOneIT.databaseProperties(props, SCHEMA);
        props.add("linyan.game-id", () -> GAME);
        props.add("linyan.provider-key", () -> KEY);
        props.add("linyan.platform-secret", () -> SECRET);
    }

    @BeforeEach
    void verifyFixtureSchema() {
        assertThat(jdbc.queryForObject("SELECT current_schema()", String.class)).isEqualTo(SCHEMA);
    }

    @AfterAll
    static void removeFixtureSchema(@Autowired JdbcTemplate jdbc) {
        assertThat(SCHEMA).matches("linyan_test_[a-f0-9]{32}");
        assertThat(jdbc.queryForObject("SELECT current_database()", String.class)).endsWith("_test");
        assertThat(jdbc.queryForObject("SELECT current_schema()", String.class)).isEqualTo(SCHEMA);
        jdbc.execute("DROP SCHEMA " + SCHEMA + " CASCADE");
    }

    @TestConfiguration
    static class FakePlatform {
        @Bean @Primary
        RestClient simulatedClient() {
            var builder = RestClient.builder().baseUrl(BASE);
            var mock = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
            mock.expect(requestTo(BASE + "provider/verify"))
                    .andExpect(header("X-Linyan-Game-Id", GAME))
                    .andExpect(header("X-Linyan-Platform-Secret", SECRET))
                    .andExpect(jsonPath("$.version").value("1.0"))
                    .andRespond(withSuccess("""
                            {"ok":true,"platformGameId":"%s","slug":"star-wangcheng"}
                            """.formatted(GAME), MediaType.APPLICATION_JSON));
            mock.expect(manyTimes(), requestTo(BASE + "tickets/exchange"))
                    .andExpect(header("X-Linyan-Platform-Secret", SECRET))
                    .andExpect(jsonPath("$.ticket").value("fixture-ticket"))
                    .andRespond(withSuccess("""
                            {"openId":"%s","isNewPlayer":true}
                            """.formatted(OPEN), MediaType.APPLICATION_JSON));
            mock.expect(manyTimes(), requestTo(BASE + "players/ack"))
                    .andExpect(jsonPath("$.openId").value(OPEN))
                    .andExpect(request -> ack.set(((org.springframework.mock.http.client.MockClientHttpRequest) request)
                            .getBodyAsString()))
                    .andRespond(withSuccess("{\"ok\":true}", MediaType.APPLICATION_JSON));
            return builder.build();
        }
    }

    @AfterEach
    void cleanupFixture() {
        jdbc.update("DELETE FROM linyan_once WHERE game_id=?", GAME);
        jdbc.update("DELETE FROM users WHERE linyan_game_id=?", GAME);
    }

    @Test
    void handshakeVerifiesRawBodyGameClockAndNonce() throws Exception {
        HttpEntity<byte[]> request = signed("HANDSHAKE", "", 0);
        var handshake = push(request).getBody();
        assertThat(handshake.path("ok").asBoolean()).isTrue();
        assertThat(handshake.path("aiNotice").asText()).isEqualTo(ApiResponse.ok(null).aiNotice());
        assertThat(handshake.size()).isEqualTo(2);
        assertThat(push(request).getStatusCode().value()).isEqualTo(401);
        assertThat(push(signed("HANDSHAKE", "", -301)).getStatusCode().value()).isEqualTo(401);
        assertThat(push(signed("HANDSHAKE", "", 360)).getStatusCode().value()).isEqualTo(401);
        HttpEntity<byte[]> original = signed("PLAYER_LAUNCH", OPEN, 0);
        var altered = new HttpEntity<>((" " + new String(original.getBody(), UTF_8)).getBytes(UTF_8), original.getHeaders());
        assertThat(push(altered).getStatusCode().value()).isEqualTo(401);
        var headers = new HttpHeaders();
        headers.putAll(original.getHeaders());
        headers.set("X-Linyan-Game-Id", "unrelated");
        assertThat(push(new HttpEntity<>(original.getBody(), headers)).getStatusCode().value()).isEqualTo(401);
        assertThat(push(signed("PLAYER_LAUNCH", "", 0)).getStatusCode().value()).isEqualTo(400);
        assertThat(push(signed("OTHER", OPEN, 0)).getStatusCode().value()).isEqualTo(400);
        assertThat(countAccounts()).isZero();
    }

    @Test
    void pushAndTicketReturnTheSameAccountAndPreserveBrowserIpPolicy() throws Exception {
        var launch = push(signed("PLAYER_LAUNCH", OPEN, 0)).getBody();
        assertThat(launch.path("ok").asBoolean()).isTrue();
        assertThat(launch.path("aiNotice").asText()).isEqualTo(ApiResponse.ok(null).aiNotice());
        String id = launch.path("playerId").asText();
        String code = launch.path("sessionToken").asText();
        assertThat(code).hasSize(43);
        assertThat(jdbc.queryForObject("SELECT registered_ip FROM users WHERE id=?", String.class, Long.valueOf(id))).isNull();
        var first = login(Map.of("sessionToken", code)).getBody().path("data");
        assertThat(first.path("userId").asText()).isEqualTo(id);
        assertThat(first.path("role").asText()).isEqualTo("PLAYER");
        assertThat(first.path("hasPlayer").asBoolean()).isFalse();
        assertThat(login(Map.of("sessionToken", code)).getStatusCode().value()).isEqualTo(400);
        assertThat(login(Map.of("ticket", "bad", "gameId", "wrong")).getStatusCode().value()).isEqualTo(400);
        var ticket = Map.of("ticket", "fixture-ticket", "gameId", GAME);
        assertThat(login(ticket).getBody().at("/data/userId").asText()).isEqualTo(id);
        assertThat(json.readTree(ack.get()).path("providerPlayerId").asText()).isEqualTo(id);
        assertThat(login(ticket).getStatusCode().value()).isEqualTo(400);
        assertThat(countAccounts()).isOne();
        var another = push(signed("PLAYER_LAUNCH", OPEN + "b", 0)).getBody();
        assertThat(login(Map.of("sessionToken", another.path("sessionToken").asText())).getStatusCode().value()).isEqualTo(409);
    }

    @Test
    void simultaneousLaunchesAndRedemptionsAreAtomic() throws Exception {
        var a = signed("PLAYER_LAUNCH", OPEN, 0);
        var b = signed("PLAYER_LAUNCH", OPEN, 0);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> push(a).getBody());
            var second = pool.submit(() -> push(b).getBody());
            assertThat(first.get().path("playerId").asText()).isNotEmpty().isEqualTo(second.get().path("playerId").asText());
            assertThat(countAccounts()).isOne();
            var code = Map.of("sessionToken", first.get().path("sessionToken").asText());
            var left = pool.submit(() -> login(code).getStatusCode().value());
            var right = pool.submit(() -> login(code).getStatusCode().value());
            assertThat(java.util.List.of(left.get(), right.get())).containsExactlyInAnyOrder(200, 400);
        }
    }

    @Test
    void expiredDisabledAndDeletedAccountsCannotUseOldCodes() throws Exception {
        var old = push(signed("PLAYER_LAUNCH", OPEN, 0)).getBody();
        jdbc.update("UPDATE linyan_once SET expires_at=now()-interval '1 second' WHERE game_id=?", GAME);
        assertThat(login(Map.of("sessionToken", old.path("sessionToken").asText())).getStatusCode().value()).isEqualTo(400);
        var launch = push(signed("PLAYER_LAUNCH", OPEN, 0)).getBody();
        var code = Map.of("sessionToken", launch.path("sessionToken").asText());
        jdbc.update("UPDATE users SET status=0 WHERE linyan_game_id=?", GAME);
        assertThat(login(code).getStatusCode().value()).isEqualTo(403);
        jdbc.update("DELETE FROM users WHERE linyan_game_id=?", GAME);
        assertThat(login(code).getStatusCode().value()).isEqualTo(400);
        assertThat(push(signed("PLAYER_LAUNCH", OPEN, 0)).getBody().path("playerId").asText())
                .isNotEqualTo(old.path("playerId").asText());
    }

    private int countAccounts() {
        return jdbc.queryForObject("SELECT count(*) FROM users WHERE linyan_game_id=?", Integer.class, GAME);
    }

    private ResponseEntity<JsonNode> login(Map<String, String> body) {
        return http.postForEntity(LOGIN, body, JsonNode.class);
    }

    private ResponseEntity<JsonNode> push(HttpEntity<byte[]> request) {
        return http.postForEntity(PUSH, request, JsonNode.class);
    }

    private HttpEntity<byte[]> signed(String event, String openId, long offset) throws Exception {
        long ts = Instant.now().getEpochSecond() + offset;
        String nonce = UUID.randomUUID().toString();
        byte[] raw = json.writerWithDefaultPrettyPrinter().writeValueAsBytes(Map.of("gameId", GAME, "slug", "star-wangcheng",
                "event", event, "timestamp", ts, "openId", openId, "nickname", "望尘"));
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(KEY.getBytes(UTF_8), "HmacSHA256"));
        mac.update((ts + "." + nonce + ".").getBytes(UTF_8));
        var h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.set("X-Linyan-Game-Id", GAME);
        h.set("X-Linyan-Timestamp", Long.toString(ts));
        h.set("X-Linyan-Nonce", nonce);
        h.set("X-Linyan-Signature", "v1=" + HexFormat.of().formatHex(mac.doFinal(raw)));
        return new HttpEntity<>(raw, h);
    }
}
