package com.wangchen.chat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wangchen.WangchenApplication;
import com.wangchen.battle.BattleRoll;
import com.wangchen.battle.BattleRoomManager;
import com.wangchen.gamedata.GameDataRegistry;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Real HTTP authentication, PostgreSQL transactions, and two-account WebSocket delivery.
 * Requires TEST_DATABASE_PASSWORD; TEST_DATABASE_URL must name a database ending in _test.
 * Every write/DDL targets this class's random schema, never public or the dev database.
 */
@SpringBootTest(classes = WangchenApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "wangchen.auth.first-user-gm=false", "wangchen.battle.enabled=true",
        "wangchen.auth.enforce-single-account-per-ip=false",
        "wangchen.cors.allowed-origins=http://localhost:5173",
        "sa-token.is-concurrent=false", "sa-token.is-share=false"
})
@Import(PhaseFourIT.FixtureConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Execution(ExecutionMode.SAME_THREAD)
@ResourceLock("wangchen_test_database")
class PhaseFourIT {
    private static final Instant NOW = Instant.parse("2026-12-11T02:00:00Z");
    private static final String SCHEMA = "phase_four_test_" + UUID.randomUUID().toString().replace("-", "");
    private static final String DEFAULT_URL = "jdbc:postgresql://127.0.0.1:55432/wangchen_test";
    private static final String PASSWORD = "PhaseFour-test-only-8";
    private final List<PhaseFourWsPeer> peers = new ArrayList<>();
    private final List<Account> accounts = new ArrayList<>();
    @Autowired private TestRestTemplate http;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper json;
    @Autowired private MutableClock clock;
    @Autowired private BattleRoomManager battles;
    @Autowired private GameDataRegistry gameData;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private com.wangchen.auth.AuthService authService;
    @LocalServerPort private int port;
    private HttpClient sockets;
    private Account alice;
    private Account bob;

    @DynamicPropertySource
    static void isolatedPostgres(DynamicPropertyRegistry properties) {
        String url = environment("TEST_DATABASE_URL", DEFAULT_URL);
        requireTestUrl(url); // Before a connection pool or Flyway can touch any database.
        if (url.matches("(?is).*[?&](currentSchema|options)=.*"))
            throw new IllegalStateException("Do not supply currentSchema/options; PhaseFourIT owns its schema");
        String password = System.getenv("TEST_DATABASE_PASSWORD");
        if (password == null || password.isBlank())
            throw new IllegalStateException("TEST_DATABASE_PASSWORD is required for PhaseFourIT");
        String isolated = url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA;
        String username = environment("TEST_DATABASE_USERNAME", "wangchen");
        properties.add("spring.datasource.url", () -> isolated);
        properties.add("spring.datasource.username", () -> username);
        properties.add("spring.datasource.password", () -> password);
        properties.add("spring.datasource.hikari.schema", () -> SCHEMA);
        properties.add("spring.flyway.url", () -> isolated);
        properties.add("spring.flyway.user", () -> username);
        properties.add("spring.flyway.password", () -> password);
        properties.add("spring.flyway.schemas", () -> SCHEMA);
        properties.add("spring.flyway.default-schema", () -> SCHEMA);
        properties.add("spring.flyway.create-schemas", () -> "true");
        properties.add("spring.flyway.clean-disabled", () -> "true");
    }

    @BeforeEach
    void freshRealAccounts() throws Exception {
        verifyConnection();
        // No identity reset: stale in-memory tokens/battle results cannot alias a later player.
        jdbc.execute("TRUNCATE TABLE " + SCHEMA + ".economy_logs, " + SCHEMA + ".chat_messages, "
                + SCHEMA + ".player_skills, " + SCHEMA + ".player_region_progress, "
                + SCHEMA + ".player_items, " + SCHEMA + ".players, " + SCHEMA + ".users, " + SCHEMA + ".market_listings, " + SCHEMA + ".moderation_logs CASCADE");
        clock.set(NOW);
        sockets = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
        alice = createAccount("甲"); bob = createAccount("乙");
    }

    @AfterEach
    void closeRealConnectionsAndSessions() throws Exception {
        org.springframework.test.util.ReflectionTestUtils.setField(authService, "enforceSingleAccountPerIp", false);
        Exception failure = null;
        for (PhaseFourWsPeer peer : peers) {
            try { peer.close(); } catch (Exception error) { if (failure == null) failure = error; }
        }
        peers.clear();
        for (Account account : accounts) post("/api/auth/logout", null, account);
        accounts.clear();
        if (sockets != null) sockets.close();
        if (failure != null) throw failure;
    }

    @AfterAll
    void dropOnlyThisOwnedSchema() {
        verifyConnection();
        assertThat(SCHEMA).matches("phase_four_test_[a-f0-9]{32}");
        jdbc.execute("DROP SCHEMA " + SCHEMA + " CASCADE");
    }

    @Autowired private com.wangchen.mail.MailService mail;

    @Test
    void mailNotificationIsPrivateAndOnlyFiresOnCommit() throws Exception {
        var a = open(alice);
        var b = open(bob);
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            mail.sendNotice(alice.playerId(), "撤回", "此信不得送达");
            tx.setRollbackOnly();
        });
        mail.send(alice.playerId(), com.wangchen.mail.MailService.Type.MARKET_PROCEEDS,
                "灵石到账", "请查收", new com.wangchen.mail.MailService.Attachments(95, List.of()));
        JsonNode payload = a.type("MAIL_NOTIFY").required("payload");
        assertThat(payload.required("latestTitle").asText()).isEqualTo("灵石到账");
        assertThat(payload.required("unreadCount").asInt()).isOne();
        assertThat(payload.required("unclaimedCount").asInt()).isOne();
        b.barrier();
        assertThat(b.frames()).noneMatch(f -> "MAIL_NOTIFY".equals(f.path("type").asText()));
    }

    @Test
    void blockedWorldMessageCannotLeakToHistoryOrOtherConnections() throws Exception {
        var a = open(alice);
        var b = open(bob);
        rejected(a, Map.of("channel", "WORLD", "content", "w w w . demo 点 c o m"), 40020);
        b.barrier();
        assertThat(b.frames()).noneMatch(PhaseFourIT::isMessage);
        assertThat(countMessages("WORLD")).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM moderation_logs WHERE player_id=? AND category='LINK'",
                Integer.class, alice.playerId())).isOne();
    }

    @Test
    void sectChatIgnoresSpoofedTargetsAndStopsAtMembershipBoundary() throws Exception {
        Account other = createAccount("丙");
        long ours = jdbc.queryForObject("INSERT INTO sects(name,leader_id) VALUES('青云门',?) RETURNING id", Long.class, alice.playerId());
        long theirs = jdbc.queryForObject("INSERT INTO sects(name,leader_id) VALUES('紫霄宫',?) RETURNING id", Long.class, other.playerId());
        jdbc.update("INSERT INTO sect_members(sect_id,player_id,role) VALUES(?,?,'LEADER'),(?,?,'DISCIPLE'),(?,?,'LEADER')",
                ours, alice.playerId(), ours, bob.playerId(), theirs, other.playerId());
        var a = open(alice); var b = open(bob); var c = open(other);
        rejected(a, Map.of("channel", "SECT", "content", "demo点com"), 40020);
        a.send("CHAT_SEND", "private-sect", Map.of("channel", "SECT", "targetId", theirs, "content", "同门共修"));
        JsonNode saved = b.type("CHAT_MSG").required("payload");
        assertThat(saved.path("content").asText()).isEqualTo("同门共修");
        assertThat(elements(history(bob, "SECT", 50, null))).containsExactly(saved);
        assertThat(history(other, "SECT", 50, null).isEmpty()).isTrue();
        c.barrier();
        assertThat(c.frames()).noneMatch(PhaseFourIT::isMessage);
        jdbc.update("DELETE FROM sect_members WHERE player_id=?", bob.playerId());
        assertThat(get("/api/chat/history?channel=SECT", bob).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        rejected(b, Map.of("channel", "SECT", "content", "旧宗门"), 40000);
    }

    @Test
    void twoAccountsExchangePersistedMessagesAndReadAscendingCursorHistory() throws Exception {
        PhaseFourWsPeer a = open(alice), b = open(bob);
        JsonNode first = sendAndReceive(a, b, alice, "甲向乙问道");
        JsonNode second = sendAndReceive(b, a, bob, "乙向甲回礼");
        clock.advance(Duration.ofMillis(1500));
        JsonNode third = sendAndReceive(a, b, alice, "再次问道");
        JsonNode history = history(alice, "WORLD", 50, null);
        assertThat(elements(history)).containsExactly(first, second, third);
        assertThat(history(bob, "WORLD", 50, null)).isEqualTo(history);
        assertThat(elements(history(bob, "WORLD", 2, null))).containsExactly(second, third);
        assertThat(elements(history(bob, "WORLD", 50, third.path("id").asLong())))
                .containsExactly(first, second);
        assertThat(history(alice, "WORLD", 50, first.path("id").asLong()).isEmpty()).isTrue();
        assertThat(history(alice, "SYSTEM", 50, null).isEmpty()).isTrue();
        // Same-clock messages still have an unambiguous ascending ID order.
        assertThat(second.path("id").asLong()).isGreaterThan(first.path("id").asLong());
        assertThat(countMessages("WORLD")).isEqualTo(3);
    }

    @Test
    void onlineListDeduplicatesTabsAndRemovesOnlyTheLastConnection() throws Exception {
        assertOnline(success(get("/api/chat/online", alice)));
        PhaseFourWsPeer a = open(alice);
        assertOnline(a.type("ONLINE_LIST").path("payload"), alice);
        PhaseFourWsPeer b = open(bob);
        assertOnline(b.type("ONLINE_LIST").path("payload"), alice, bob);
        a.await(frame -> onlineCount(frame, 2), "two players online");
        PhaseFourWsPeer secondTab = open(alice);
        assertOnline(secondTab.type("ONLINE_LIST").path("payload"), alice, bob);
        assertOnline(success(get("/api/chat/online", bob)), alice, bob);
        secondTab.close();
        a.barrier(); b.barrier();
        assertOnline(success(get("/api/chat/online", bob)), alice, bob);
        a.close();
        JsonNode lastDisconnect = b.await(frame -> onlineCount(frame, 1)
                && frame.path("payload").path("players").get(0).path("playerId").asLong() == bob.playerId(),
                "last Alice connection removed");
        assertOnline(lastDisconnect.path("payload"), bob);
        assertOnline(success(get("/api/chat/online", bob)), bob);
        b.close();
        assertOnline(success(get("/api/chat/online", alice)));
    }

    @Test
    void channelAndLengthValidationNeverPersistsOrBroadcastsRejectedMessages() throws Exception {
        PhaseFourWsPeer a = open(alice), b = open(bob);
        for (String channel : List.of("SYSTEM", "TEAM", "SECT", "world", "PRIVATE")) {
            rejected(a, Map.of("channel", channel, "content", "不应发布"), 40000);
            assertThat(get("/api/chat/history?channel=" + channel, alice).getStatusCode())
                    .isEqualTo(channel.equals("SYSTEM") ? HttpStatus.OK : HttpStatus.BAD_REQUEST);
        }
        for (Object content : List.of("", "   ", "界".repeat(501), "😀".repeat(501),
                "坏\n消息", 7, true, List.of("文字")))
            rejected(a, Map.of("channel", "WORLD", "content", content), 40000);
        rejected(a, Map.of("channel", "WORLD"), 40000);
        b.barrier();
        assertThat(countMessages("WORLD")).isZero();
        assertThat(countMessages("SYSTEM")).isZero();
        assertThat(b.frames()).noneMatch(PhaseFourIT::isMessage);
        for (String accepted : List.of("一", "界".repeat(499), "界".repeat(500), "😀".repeat(500))) {
            sendAndReceive(a, b, alice, accepted);
            clock.advance(Duration.ofMillis(1500));
        }
        assertThat(countMessages("WORLD")).isEqualTo(4);
    }

    @Test
    void clientCannotForgeTheAuthenticatedSenderOrServerAssignedMessageFields() throws Exception {
        PhaseFourWsPeer a = open(alice), b = open(bob);
        String content = "冒名字段必须被忽略";
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("channel", "WORLD"); payload.put("content", content);
        payload.put("senderId", bob.playerId()); payload.put("senderName", bob.daoName());
        payload.put("playerId", bob.playerId()); payload.put("userId", bob.userId());
        payload.put("id", Long.MAX_VALUE); payload.put("createdAt", "2000-01-01T00:00:00Z");
        payload.put("targetId", bob.playerId());
        a.send(Map.of("type", "CHAT_SEND", "reqId", "spoof", "payload", payload,
                "playerId", bob.playerId(), "senderId", bob.playerId()));
        JsonNode received = b.chat(content).path("payload");
        assertThat(a.chat(content).path("payload")).isEqualTo(received);
        assertMessage(received, "WORLD", alice, content);
        assertThat(received.path("id").asLong()).isNotEqualTo(Long.MAX_VALUE);
        assertThat(jdbc.queryForObject("SELECT target_id FROM chat_messages WHERE id=?", Long.class,
                received.path("id").asLong())).isNull();
    }

    @Test
    void throttleIsPerPlayerAcrossConnectionsAndAcceptsTheExact1500MillisecondBoundary() throws Exception {
        PhaseFourWsPeer a = open(alice), secondTab = open(alice), b = open(bob);
        sendAndReceive(a, b, alice, "首次发言");
        assertThat(secondTab.chat("首次发言").path("payload").path("senderId").asLong())
                .isEqualTo(alice.playerId());
        rejected(secondTab, Map.of("channel", "WORLD", "content", "跨连接立即发送"), 42900);
        sendAndReceive(b, a, bob, "乙不受甲节流影响");
        clock.advance(Duration.ofMillis(1499));
        rejected(secondTab, Map.of("channel", "WORLD", "content", "还差一毫秒"), 42900);
        clock.advance(Duration.ofMillis(1));
        sendAndReceive(secondTab, b, alice, "正好1500毫秒");
        b.barrier();
        assertThat(countMessages("WORLD")).isEqualTo(3);
        assertThat(history(bob, "WORLD", 50, null).toString())
                .doesNotContain("跨连接立即发送", "还差一毫秒");
    }

    @Test
    void unauthenticatedRequestsAndMalformedHistoryParametersAreRejected() throws Exception {
        assertThat(get("/api/chat/history?channel=WORLD&limit=50", null).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(get("/api/chat/online", null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        rejectHandshake(null); rejectHandshake("invalid-token");
        for (String query : List.of("limit=0", "limit=101", "limit=-1", "limit=1.5",
                "beforeId=0", "beforeId=-1", "beforeId=9223372036854775808", "beforeId=abc"))
            assertThat(get("/api/chat/history?channel=WORLD&" + query, alice).getStatusCode())
                    .as(query).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void logoutInvalidatesEveryTabAndStopsReceivingAndSending() throws Exception {
        revokedSession(false);
    }

    @Test
    void replacementLoginInvalidatesEveryOldTabAndAllowsANewConnection() throws Exception {
        revokedSession(true);
    }

    @Test
    void breakthroughBroadcastIsVisibleOnlyAfterCommitAndMatchesSystemHistory() throws Exception {
        PhaseFourWsPeer a = open(alice), b = open(bob);
        jdbc.update("UPDATE players SET exp=120 WHERE id=?", alice.playerId());
        // Block the final audit INSERT, after the system message has been inserted/published.
        // A PONG barrier while the writer is blocked deterministically exposes eager broadcasts.
        try (AuditGate gate = new AuditGate("BREAKTHROUGH");
             var executor = Executors.newSingleThreadExecutor()) {
            var result = executor.submit(() -> post("/api/player/breakthrough", Map.of("pillCount", 1), alice));
            try {
                gate.awaitBlockedWriter();
                b.barrier(); a.barrier();
                assertThat(countMessages("SYSTEM")).isZero();
                assertThat(b.frames()).noneMatch(frame -> "SYSTEM_BROADCAST".equals(frame.path("type").asText()));
                assertThat(result.isDone()).isFalse();
            } finally { gate.release(); }
            assertThat(success(result.get(15, TimeUnit.SECONDS)).path("success").asBoolean()).isTrue();
        }
        JsonNode message = b.type("SYSTEM_BROADCAST").path("payload");
        assertThat(a.type("SYSTEM_BROADCAST").path("payload")).isEqualTo(message);
        assertSystemMessage(message, alice.daoName());
        assertThat(elements(history(bob, "SYSTEM", 50, null))).containsExactly(message);
        assertThat(history(bob, "WORLD", 50, null).isEmpty()).isTrue();
        assertThat(jdbc.queryForObject("SELECT realm_order FROM players WHERE id=?", Integer.class, alice.playerId()))
                .isEqualTo(2);
    }

    @Test
    void breakthroughAuditFailureRollsBackMessageAndNeverBroadcasts() throws Exception {
        PhaseFourWsPeer a = open(alice), b = open(bob);
        jdbc.update("UPDATE players SET exp=120 WHERE id=?", alice.playerId());
        Map<String, Object> before = player(alice);
        List<Map<String, Object>> bag = inventory(alice);
        rejectAudit("BREAKTHROUGH");
        try {
            assertThat(post("/api/player/breakthrough", Map.of("pillCount", 1), alice).getStatusCode())
                    .isEqualTo(HttpStatus.CONFLICT);
        } finally { allowAudit(); }
        a.barrier(); b.barrier();
        assertThat(player(alice)).isEqualTo(before);
        assertThat(inventory(alice)).isEqualTo(bag);
        assertThat(countMessages("SYSTEM")).isZero();
        assertThat(history(bob, "SYSTEM", 50, null).isEmpty()).isTrue();
        assertNoSystemFrames(a, b);
    }

    @Test
    void activeBattleAndChatSurviveSharedSocketReconnectWithoutReplayingAnAction() throws Exception {
        jdbc.update("UPDATE players SET atk=20,spd=100 WHERE id=?", alice.playerId());
        JsonNode initial = json.readTree(json.writeValueAsString(
                new TransactionTemplate(transactionManager).execute(status ->
                        battles.start(alice.playerId(), "wild_bluestone", "monster_demon_wolf", gameData.bundle()))));
        PhaseFourWsPeer a = open(alice), b = open(bob);
        assertThat(a.type("BATTLE_UPDATE").path("payload")).isEqualTo(initial);
        sendAndReceive(a, b, alice, "斗法途中仍可传音");
        JsonNode firstTurn = attack(a, initial, "before-reconnect");
        assertThat(firstTurn.path("status").asText()).isEqualTo("ACTIVE");
        assertThat(firstTurn.path("revision").asLong()).isEqualTo(1);
        JsonNode exchange = firstTurn.required("lastTurnEvents");
        assertThat(exchange).hasSize(2);
        assertThat(exchange.required(0).required("actor").asText()).isEqualTo("player");
        assertThat(exchange.required(1).required("actor").asText()).isEqualTo("enemy");
        for (JsonNode hit : exchange) {
            assertThat(hit.required("damage").asInt()).isPositive();
            assertThat(hit.required("dodged").booleanValue()).isFalse();
            assertThat(hit.required("crit").booleanValue()).isFalse();
        }
        a.close();
        PhaseFourWsPeer resumed = open(alice);
        assertThat(resumed.type("BATTLE_UPDATE").path("payload")).isEqualTo(firstTurn);
        assertThat(success(get("/api/battle/current", alice))).isEqualTo(firstTurn);
        resumed.barrier(); b.barrier();
        assertThat(success(get("/api/battle/current", alice))).isEqualTo(firstTurn);
        JsonNode secondTurn = attack(resumed, firstTurn, "after-reconnect");
        assertThat(secondTurn.path("revision").asLong()).isEqualTo(2);
        assertThat(secondTurn.path("round").asInt()).isEqualTo(firstTurn.path("round").asInt() + 1);
        clock.advance(Duration.ofMillis(1500));
        sendAndReceive(resumed, b, alice, "重连后战局和传音均正常");
        assertThat(success(get("/api/battle/current", alice))).isEqualTo(secondTurn);
        assertThat(jdbc.queryForObject("SELECT flags->>'activeBattleId' FROM players WHERE id=?",
                String.class, alice.playerId())).isEqualTo(initial.path("battleId").asText());
    }

    @Test
    void enforcedIpDeathReincarnationDeliversTerminalToBothTabsAndObituaryToOtherPlayer() throws Exception {
        org.springframework.test.util.ReflectionTestUtils.setField(authService, "enforceSingleAccountPerIp", true);
        jdbc.update("UPDATE users SET registered_ip='127.0.0.1' WHERE id=?", alice.userId());
        var blocked = post("/api/auth/register", credentials("duplicate_ip_" + UUID.randomUUID().toString().substring(0,8)), null);
        assertThat(blocked.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(blocked.getBody().path("message").asText()).contains("IP");
        jdbc.update("UPDATE players SET hp=1,def=0,spd=1,spirit_stones=41,vitals_updated_at=? WHERE id=?",
                java.sql.Timestamp.from(clock.instant()), alice.playerId());
        JsonNode initial = json.valueToTree(new TransactionTemplate(transactionManager).execute(status ->
                battles.start(alice.playerId(), "wild_bluestone", "monster_demon_wolf", gameData.bundle())));
        PhaseFourWsPeer a = open(alice), tab = open(alice), b = open(bob);
        a.type("BATTLE_UPDATE"); tab.type("BATTLE_UPDATE");
        JsonNode death = attack(a, initial, "permanent-death");
        assertThat(death.path("accountDeleted").asBoolean()).isTrue();
        assertThat(death.required("lastTurnEvents")).hasSize(1);
        assertThat(death.required("lastTurnEvents").required(0).required("actor").asText()).isEqualTo("enemy");
        assertThat(death.path("deathSummary").path("daoName").asText()).isEqualTo(alice.daoName());
        assertThat(tab.type("BATTLE_UPDATE").path("payload")).isEqualTo(death);
        assertThat(b.type("SYSTEM_BROADCAST").path("payload").path("content").asText()).contains("道消身陨", alice.daoName());
        a.awaitClosedWithCode(4410); tab.awaitClosedWithCode(4410);
        assertThat(a.frames()).noneMatch(frame -> "ERROR".equals(frame.path("type").asText()));
        assertThat(tab.frames()).noneMatch(frame -> "ERROR".equals(frame.path("type").asText()));
        assertThat(get("/api/player/me", alice).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        rejectHandshake(alice.token());
        for (String table : List.of("player_items","player_region_progress","player_skills"))
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE player_id=?", Long.class, alice.playerId())).isZero();
        JsonNode ranking = success(get("/api/ranking", bob));
        assertThat(ranking.path("totalPlayers").asInt()).isEqualTo(1);
        assertThat(elements(ranking.path("entries"))).noneMatch(row -> row.path("playerId").asLong() == alice.playerId());
        assertThat(success(post("/api/auth/register", credentials(alice.username()), null)).path("userId").asLong()).isNotEqualTo(alice.userId());
        JsonNode login = success(post("/api/auth/login", credentials(alice.username()), null));
        Account reincarnated = new Account(alice.username(), login.path("tokenName").asText(), login.path("tokenValue").asText(),
                login.path("userId").asLong(),0,alice.daoName());
        accounts.add(reincarnated);
        assertThat(success(post("/api/player/create", Map.of("daoName",alice.daoName(),"avatarCode","actor_cultivator_cyan"),reincarnated)).path("daoName").asText()).isEqualTo(alice.daoName());
        assertThat(audits("PLAYER_DEATH")).isEqualTo(1);
        b.barrier();
    }

    @Test
    void concurrentSameIpRegistrationAllowsExactlyOneAndLoginCanChangeNetwork() throws Exception {
        org.springframework.test.util.ReflectionTestUtils.setField(authService, "enforceSingleAccountPerIp", true);
        var start = new java.util.concurrent.CountDownLatch(1);
        String suffix = UUID.randomUUID().toString().substring(0,8);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var futures = new ArrayList<java.util.concurrent.Future<Integer>>();
            for (int i=0; i<2; i++) {
                String username = "iprace" + i + suffix;
                futures.add(executor.submit(() -> {
                    start.await();
                    try { authService.register(username,PASSWORD,"198.51.100.23"); return 200; }
                    catch (com.wangchen.common.BusinessException error) { return error.getCode(); }
                }));
            }
            start.countDown();
            assertThat(List.of(futures.get(0).get(15,TimeUnit.SECONDS),futures.get(1).get(15,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,409);
        }
        assertThat(authService.register("other" + suffix,PASSWORD,"198.51.100.24")).containsKey("userId");
        String username = jdbc.queryForObject("SELECT username FROM users WHERE registered_ip='198.51.100.23'",String.class);
        // HTTP login comes from loopback: the account remains valid after changing network.
        JsonNode login = success(post("/api/auth/login",credentials(username),null));
        accounts.add(new Account(username,login.path("tokenName").asText(),login.path("tokenValue").asText(),login.path("userId").asLong(),0,""));
        assertThat(jdbc.queryForObject("SELECT last_login_ip FROM users WHERE username=?",String.class,username)).isEqualTo("127.0.0.1");
    }

    @Test
    void realBattleRareDropsCommitOneAuditAndOneBroadcastPerItemToTheOtherAccount() throws Exception {
        JsonNode initial = startBattle(true);
        PhaseFourWsPeer a = open(alice), b = open(bob);
        JsonNode victory = attack(a, initial, "rare-victory");
        assertThat(victory.path("status").asText()).isEqualTo("VICTORY");
        assertRareDropsAndBroadcasts(b);
        assertThat(audits("BATTLE_LOOT")).isEqualTo(1);
        a.send("BATTLE_ACTION", "repeat-victory", attackRequest(initial));
        assertThat(a.error("repeat-victory").path("payload").path("code").asInt()).isIn(409, 40900);
        b.barrier();
        assertThat(countMessages("SYSTEM")).isEqualTo(2);
        assertThat(b.frames().stream().filter(frame -> "SYSTEM_BROADCAST".equals(frame.path("type").asText())).count())
                .isEqualTo(2);
        assertThat(audits("BATTLE_LOOT")).isEqualTo(1);
    }

    @Test
    void rareBattleAuditFailureRollsBackLootAndBroadcastThenSameRevisionCanCommitOnce() throws Exception {
        JsonNode initial = startBattle(true);
        PhaseFourWsPeer a = open(alice), b = open(bob);
        Map<String, Object> before = player(alice);
        List<Map<String, Object>> bag = inventory(alice);
        rejectAudit("BATTLE_LOOT");
        try {
            a.send("BATTLE_ACTION", "rollback-loot", attackRequest(initial));
            assertThat(a.error("rollback-loot").path("payload").path("code").asInt()).isEqualTo(50000);
        } finally { allowAudit(); }
        a.barrier(); b.barrier();
        assertThat(player(alice)).isEqualTo(before);
        assertThat(inventory(alice)).isEqualTo(bag);
        assertThat(audits("BATTLE_LOOT")).isZero();
        assertThat(countMessages("SYSTEM")).isZero();
        assertNoSystemFrames(a, b);
        assertThat(success(get("/api/battle/current", alice))).isEqualTo(initial);
        assertThat(attack(a, initial, "retry-loot").path("status").asText()).isEqualTo("VICTORY");
        assertRareDropsAndBroadcasts(b);
        assertThat(audits("BATTLE_LOOT")).isEqualTo(1);
    }

    private void assertRareDropsAndBroadcasts(PhaseFourWsPeer peer) throws Exception {
        List<JsonNode> messages = List.of(peer.type("SYSTEM_BROADCAST").required("payload"),
                peer.type("SYSTEM_BROADCAST").required("payload"));
        for (JsonNode message : messages) assertSystemMessage(message, alice.daoName());
        for (String code : List.of("equip_jade_sword", "equip_wind_pendant")) {
            String name = gameData.require("items", code).required("name").asText();
            assertThat(messages.stream().filter(m -> m.required("content").asText().contains(name)).count()).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM player_items WHERE player_id=? AND item_code=?",
                    Long.class, alice.playerId(), code)).isEqualTo(1);
        }
        peer.barrier();
        assertThat(peer.frames().stream().filter(frame -> "SYSTEM_BROADCAST".equals(frame.path("type").asText())).count())
                .isEqualTo(2);
        assertThat(countMessages("SYSTEM")).isEqualTo(2);
        assertThat(elements(history(bob, "SYSTEM", 50, null))).containsExactlyElementsOf(messages);
    }

    @Test
    void realBattleOrdinaryHerbsAndPotionsAreAwardedWithoutSystemBroadcast() throws Exception {
        JsonNode initial = startBattle(false);
        PhaseFourWsPeer a = open(alice), b = open(bob);
        assertThat(attack(a, initial, "ordinary-victory").path("status").asText()).isEqualTo("VICTORY");
        a.barrier(); b.barrier();
        assertThat(audits("BATTLE_LOOT")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT coalesce(sum(quantity),0) FROM player_items WHERE player_id=? AND item_code='mat_spirit_herb'",
                Long.class, alice.playerId())).isPositive();
        assertThat(jdbc.queryForObject("SELECT coalesce(sum(quantity),0) FROM player_items WHERE player_id=? AND item_code='elixir_hp_small'",
                Long.class, alice.playerId())).isGreaterThan(5);
        assertThat(countMessages("SYSTEM")).isZero();
        assertNoSystemFrames(a, b);
    }

    private void revokedSession(boolean replacementLogin) throws Exception {
        PhaseFourWsPeer a = open(alice), tab = open(alice), b = open(bob);
        Account replacement = null;
        if (replacementLogin) {
            JsonNode login = success(post("/api/auth/login", credentials(alice.username()), null));
            replacement = new Account(alice.username(), login.path("tokenName").asText(),
                    login.path("tokenValue").asText(), alice.userId(), alice.playerId(), alice.daoName());
            accounts.add(replacement);
            assertThat(replacement.token()).isNotEqualTo(alice.token());
        } else success(post("/api/auth/logout", null, alice));
        // A REST online read also prunes invalid connections, without waiting for the 5s scheduler.
        assertOnline(success(get("/api/chat/online", bob)), bob);
        a.awaitClosed(); tab.awaitClosed();
        assertThat(get("/api/chat/history?channel=WORLD", alice).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(get("/api/chat/online", alice).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        rejectHandshake(alice.token());
        b.send("CHAT_SEND", "after-revocation", Map.of("channel", "WORLD", "content", "失效连接不应收到"));
        b.chat("失效连接不应收到"); b.barrier();
        for (PhaseFourWsPeer old : List.of(a, tab))
            assertThat(old.frames()).noneMatch(frame -> "失效连接不应收到"
                    .equals(frame.path("payload").path("content").asText()));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM chat_messages WHERE sender_id=?", Long.class, alice.playerId())).isZero();
        if (replacement != null) {
            PhaseFourWsPeer fresh = open(replacement);
            assertOnline(fresh.type("ONLINE_LIST").path("payload"), replacement, bob);
            sendAndReceive(fresh, b, replacement, "新会话可正常发送");
        }
    }

    private JsonNode startBattle(boolean rare) throws Exception {
        jdbc.update("UPDATE players SET atk=10000, spd=1000 WHERE id=?", alice.playerId());
        Map<String, Object> bundle = new LinkedHashMap<>(gameData.bundle());
        ArrayNode monsters = ((JsonNode) bundle.get("monsters")).deepCopy();
        ObjectNode wolf = null;
        for (JsonNode monster : monsters)
            if ("monster_demon_wolf".equals(monster.path("code").asText())) wolf = (ObjectNode) monster;
        assertThat(wolf).isNotNull();
        ArrayNode drops = json.createArrayNode();
        for (JsonNode original : wolf.path("drops")) {
            if (original.path("broadcast").asBoolean() == rare) {
                ObjectNode guaranteed = original.deepCopy(); guaranteed.put("chance", 1.0); drops.add(guaranteed);
            }
        }
        assertThat(drops.isEmpty()).as("real monster config contains the requested drop category").isFalse();
        if (rare) assertThat(drops.toString()).contains("equip_jade_sword", "equip_wind_pendant");
        wolf.set("drops", drops); bundle.put("monsters", monsters);
        return json.readTree(json.writeValueAsString(new TransactionTemplate(transactionManager).execute(status ->
                battles.start(alice.playerId(), "wild_bluestone", "monster_demon_wolf", bundle))));
    }

    private JsonNode attack(PhaseFourWsPeer peer, JsonNode initial, String reqId) throws Exception {
        peer.send("BATTLE_ACTION", reqId, attackRequest(initial));
        return peer.await(frame -> "BATTLE_UPDATE".equals(frame.path("type").asText())
                && reqId.equals(frame.path("reqId").asText()), "committed battle update").path("payload");
    }

    private Map<String, Object> attackRequest(JsonNode initial) {
        return Map.of("battleId", initial.path("battleId").asText(),
                "expectedRevision", initial.path("revision").asLong(), "actionType", "ATTACK");
    }

    private void rejected(PhaseFourWsPeer peer, Object payload, int code) throws Exception {
        String reqId = UUID.randomUUID().toString();
        peer.send("CHAT_SEND", reqId, payload);
        assertThat(peer.error(reqId).path("payload").path("code").asInt()).isEqualTo(code);
    }

    private JsonNode sendAndReceive(PhaseFourWsPeer sender, PhaseFourWsPeer recipient, Account account, String content) throws Exception {
        sender.send("CHAT_SEND", UUID.randomUUID().toString(), Map.of("channel", "WORLD", "content", content));
        JsonNode message = recipient.chat(content).path("payload");
        assertThat(sender.chat(content).path("payload")).isEqualTo(message);
        assertMessage(message, "WORLD", account, content);
        return message;
    }

    private void assertMessage(JsonNode message, String channel, Account sender, String content) throws Exception {
        assertThat(fieldNames(message)).containsExactlyInAnyOrder("id", "channel", "senderId", "senderName", "content", "createdAt");
        assertThat(message.path("id").asLong()).isPositive();
        assertThat(message.path("channel").asText()).isEqualTo(channel);
        assertThat(message.path("content").asText()).isEqualTo(content);
        assertThat(Instant.parse(message.path("createdAt").asText())).isEqualTo(clock.instant());
        if (sender != null) {
            assertThat(message.path("senderId").asLong()).isEqualTo(sender.playerId());
            assertThat(message.path("senderName").asText()).isEqualTo(sender.daoName());
        }
        JsonNode saved = jdbc.queryForObject("SELECT * FROM chat_messages WHERE id=?", (rs, row) -> {
            ObjectNode node = json.createObjectNode().put("id", rs.getLong("id")).put("channel", rs.getString("channel"))
                    .put("senderName", rs.getString("sender_name")).put("content", rs.getString("content"))
                    .put("createdAt", rs.getTimestamp("created_at").toInstant().toString());
            Long id = rs.getObject("sender_id", Long.class);
            if (id == null) node.putNull("senderId"); else node.put("senderId", id);
            return node;
        }, message.path("id").asLong());
        // Normalize JDBC LongNode versus the JSON client's compact IntNode representation.
        assertThat(json.readTree(saved.toString())).isEqualTo(message);
    }

    private void assertSystemMessage(JsonNode message, String playerName) throws Exception {
        assertMessage(message, "SYSTEM", null, message.path("content").asText());
        assertThat(message.path("senderId").isNull()).isTrue();
        assertThat(message.path("senderName").asText()).isNotBlank();
        assertThat(message.path("content").asText()).contains(playerName);
    }

    private void assertOnline(JsonNode online, Account... expected) {
        assertThat(fieldNames(online)).containsExactlyInAnyOrder("count", "players");
        assertThat(online.path("count").asInt()).isEqualTo(expected.length);
        List<JsonNode> players = elements(online.path("players"));
        assertThat(players).hasSize(expected.length);
        assertThat(players.stream().map(node -> node.path("playerId").asLong()).distinct().count()).isEqualTo(expected.length);
        for (Account account : expected) {
            JsonNode player = players.stream().filter(node -> node.path("playerId").asLong() == account.playerId()).findFirst().orElseThrow();
            assertThat(fieldNames(player)).containsExactlyInAnyOrder("playerId", "daoName", "avatarCode", "realmCode", "realmOrder", "regionCode");
            assertThat(player.path("daoName").asText()).isEqualTo(account.daoName());
            assertThat(player.path("avatarCode").asText()).isEqualTo("actor_cultivator_cyan");
            assertThat(player.path("realmCode").asText()).isEqualTo("LIANQI_1");
            assertThat(player.path("realmOrder").asInt()).isEqualTo(1);
            assertThat(player.path("regionCode").asText()).isEqualTo("wild_bluestone");
        }
    }

    private Account createAccount(String prefix) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String username = "phase4_" + suffix;
        success(post("/api/auth/register", credentials(username), null));
        JsonNode login = success(post("/api/auth/login", credentials(username), null));
        Account session = new Account(username, login.path("tokenName").asText(), login.path("tokenValue").asText(),
                login.path("userId").asLong(), 0, prefix + suffix.substring(0, 8));
        accounts.add(session);
        JsonNode player = success(post("/api/player/create", Map.of("daoName", session.daoName(),
                "avatarCode", "actor_cultivator_cyan"), session));
        Account account = new Account(username, session.tokenName(), session.token(), session.userId(),
                player.path("id").asLong(), session.daoName());
        accounts.set(accounts.size() - 1, account);
        return account;
    }

    private PhaseFourWsPeer open(Account account) throws Exception {
        PhaseFourWsPeer peer = PhaseFourWsPeer.connect(sockets, json, wsUri(account.token())); peers.add(peer); return peer;
    }

    private void rejectHandshake(String token) {
        assertThatThrownBy(() -> sockets.newWebSocketBuilder().header("Origin", "http://localhost:5173")
                .buildAsync(wsUri(token), new WebSocket.Listener() {}).get(8, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class).hasCauseInstanceOf(WebSocketHandshakeException.class);
    }

    private URI wsUri(String token) {
        return URI.create("ws://127.0.0.1:" + port + "/ws/game"
                + (token == null ? "" : "?token=" + URLEncoder.encode(token, StandardCharsets.UTF_8)));
    }

    private ResponseEntity<JsonNode> get(String path, Account account) {
        return http.exchange(path, HttpMethod.GET, new HttpEntity<>(headers(account)), JsonNode.class);
    }

    private ResponseEntity<JsonNode> post(String path, Object payload, Account account) {
        return http.exchange(path, HttpMethod.POST, new HttpEntity<>(payload, headers(account)), JsonNode.class);
    }

    private HttpHeaders headers(Account account) {
        HttpHeaders headers = new HttpHeaders(); headers.setContentType(MediaType.APPLICATION_JSON);
        if (account != null) headers.set(account.tokenName(), account.token()); return headers;
    }

    private JsonNode success(ResponseEntity<JsonNode> response) {
        assertThat(response.getStatusCode()).as("HTTP response: %s", response.getBody()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().path("code").asInt()).isZero();
        return response.getBody().path("data");
    }

    private JsonNode history(Account account, String channel, int limit, Long beforeId) {
        JsonNode messages = success(get("/api/chat/history?channel=" + channel + "&limit=" + limit
                + (beforeId == null ? "" : "&beforeId=" + beforeId), account));
        assertThat(messages.isArray()).as("data is the message array").isTrue(); return messages;
    }

    private Map<String, Object> player(Account account) { return jdbc.queryForMap("SELECT * FROM players WHERE id=?", account.playerId()); }
    private List<Map<String, Object>> inventory(Account account) { return jdbc.queryForList("SELECT * FROM player_items WHERE player_id=? ORDER BY id", account.playerId()); }
    private long countMessages(String channel) { return jdbc.queryForObject("SELECT count(*) FROM chat_messages WHERE channel=?", Long.class, channel); }
    private long audits(String type) { return jdbc.queryForObject("SELECT count(*) FROM economy_logs WHERE player_id=? AND source_type=?", Long.class, alice.playerId(), type); }
    private void rejectAudit(String type) {
        assertThat(type).isIn("BREAKTHROUGH", "BATTLE_LOOT");
        jdbc.execute("ALTER TABLE " + SCHEMA + ".economy_logs ADD CONSTRAINT phase4_reject_audit CHECK (source_type <> '" + type + "') NOT VALID");
    }
    private void allowAudit() { jdbc.execute("ALTER TABLE " + SCHEMA + ".economy_logs DROP CONSTRAINT phase4_reject_audit"); }

    private void verifyConnection() {
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            requireTestUrl(connection.getMetaData().getURL());
            try (var statement = connection.createStatement(); var rows = statement.executeQuery("SELECT current_database(), current_schema()")) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getString(1)).matches("[A-Za-z0-9_]+_test");
                assertThat(rows.getString(2)).isEqualTo(SCHEMA);
            }
            return null;
        });
    }

    private static void requireTestUrl(String url) {
        if (url == null || !url.startsWith("jdbc:postgresql://")
                || !URI.create(url.substring(5)).getPath().matches("/[A-Za-z0-9_]+_test"))
            throw new IllegalStateException("PhaseFourIT refuses non-PostgreSQL or non-_test database URLs");
    }
    private static String environment(String name, String fallback) { String value = System.getenv(name); return value == null || value.isBlank() ? fallback : value; }
    private static Map<String, String> credentials(String username) { return Map.of("username", username, "password", PASSWORD); }
    private static List<JsonNode> elements(JsonNode array) { List<JsonNode> result = new ArrayList<>(); array.forEach(result::add); return result; }
    private static List<String> fieldNames(JsonNode object) { List<String> names = new ArrayList<>(); object.fieldNames().forEachRemaining(names::add); return names; }
    private static boolean onlineCount(JsonNode frame, int count) { return "ONLINE_LIST".equals(frame.path("type").asText()) && frame.path("payload").path("count").asInt() == count; }
    private static boolean isMessage(JsonNode frame) { return List.of("CHAT_MSG", "SYSTEM_BROADCAST").contains(frame.path("type").asText()); }
    private static void assertNoSystemFrames(PhaseFourWsPeer... peers) {
        for (PhaseFourWsPeer peer : peers) assertThat(peer.frames()).noneMatch(frame -> "SYSTEM_BROADCAST".equals(frame.path("type").asText()));
    }

    private record Account(String username, String tokenName, String token, long userId, long playerId, String daoName) {}

    /** A database gate, not a fake service: pauses the real final INSERT until explicitly released. */
    private final class AuditGate implements AutoCloseable {
        private final int key = UUID.randomUUID().hashCode() & Integer.MAX_VALUE;
        private final Connection holder;
        private boolean released;
        AuditGate(String source) throws Exception {
            assertThat(source).isEqualTo("BREAKTHROUGH");
            holder = jdbc.getDataSource().getConnection(); holder.setAutoCommit(false);
            try (var statement = holder.prepareStatement("SELECT pg_advisory_xact_lock(19404, ?)")) {
                statement.setInt(1, key); statement.execute();
            }
            jdbc.execute("CREATE FUNCTION " + SCHEMA + ".phase4_wait_audit() RETURNS trigger LANGUAGE plpgsql AS $$ "
                    + "BEGIN IF NEW.source_type='BREAKTHROUGH' THEN PERFORM pg_advisory_xact_lock(19404, " + key
                    + "); END IF; RETURN NEW; END; $$");
            jdbc.execute("CREATE TRIGGER phase4_wait_audit BEFORE INSERT ON " + SCHEMA
                    + ".economy_logs FOR EACH ROW EXECUTE FUNCTION " + SCHEMA + ".phase4_wait_audit()");
        }
        void awaitBlockedWriter() {
            long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
            while (System.nanoTime() < deadline) {
                Long waiting = jdbc.queryForObject("SELECT count(*) FROM pg_locks WHERE locktype='advisory' "
                        + "AND database=(SELECT oid FROM pg_database WHERE datname=current_database()) "
                        + "AND classid=19404 AND objid=? AND NOT granted", Long.class, key);
                if (waiting != null && waiting > 0) return;
                Thread.onSpinWait();
            }
            throw new AssertionError("The real breakthrough writer never reached the audit gate");
        }
        void release() throws Exception { if (!released) { holder.commit(); released = true; } }
        @Override public void close() throws Exception {
            try { release(); } finally { holder.close(); }
            jdbc.execute("DROP TRIGGER phase4_wait_audit ON " + SCHEMA + ".economy_logs");
            jdbc.execute("DROP FUNCTION " + SCHEMA + ".phase4_wait_audit()");
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FixtureConfiguration {
        @Bean @Primary MutableClock phaseFourClock() { return new MutableClock(); }
        @Bean @Primary BattleRoll phaseFourBattleRoll() {
            return new BattleRoll() {
                @Override public double random() { return 0.5; }
                @Override public long between(long minimum, long maximum) { return minimum; }
            };
        }
    }

    static final class MutableClock extends Clock {
        private final AtomicReference<Instant> now = new AtomicReference<>(NOW);
        void set(Instant instant) { now.set(instant); }
        void advance(Duration duration) { now.updateAndGet(instant -> instant.plus(duration)); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) {
            if (!ZoneOffset.UTC.equals(zone)) throw new IllegalArgumentException("PhaseFourIT uses UTC"); return this;
        }
        @Override public Instant instant() { return now.get(); }
    }
}
