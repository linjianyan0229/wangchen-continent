package com.wangchen.moderation;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.chat.ChatService;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.gm.GmPlayerSectRequest;
import com.wangchen.gm.GmService;
import com.wangchen.player.PlayerService;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.hikari.maximum-pool-size=2", "spring.datasource.hikari.connection-timeout=4000",
        "MODERATION_EXTRA_RULES_PATH="})
@DirtiesContext
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@ResourceLock("wangchen_test_database")
class ModerationIT {
    private static final String SCHEMA = "moderation_test_" + UUID.randomUUID().toString().replace("-", "");
    private static final Instant NOW = Instant.parse("2026-12-12T07:00:00Z");
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @Autowired ChatService chat;
    @Autowired PlayerService players;
    @Autowired GmService gm;
    @Autowired ObjectMapper json;
    // Scheduled jobs also read this clock while tests advance it across the moderation window.
    private static volatile Instant currentTime = NOW;
    @TestBean TimeProvider time;

    static TimeProvider time() {
        return new TimeProvider(java.time.Clock.systemUTC()) {
            @Override public Instant now() { return currentTime; }
        };
    }

    private long user;
    private long player;

    @DynamicPropertySource
    static void isolatedDatabase(DynamicPropertyRegistry properties) {
        String url = System.getenv().getOrDefault("TEST_DATABASE_URL", "jdbc:postgresql://127.0.0.1:55432/wangchen_test");
        String password = System.getenv("TEST_DATABASE_PASSWORD");
        String username = System.getenv().getOrDefault("TEST_DATABASE_USERNAME", "wangchen");
        if (!url.matches("jdbc:postgresql://[a-zA-Z0-9.-]+(:[0-9]+)?/[a-zA-Z0-9_]+_test")
                || password == null || password.isBlank()) throw new IllegalStateException("Requires an isolated _test database");
        String isolated = url + "?currentSchema=" + SCHEMA;
        properties.add("spring.datasource.url", () -> isolated);
        properties.add("spring.datasource.username", () -> username);
        properties.add("spring.datasource.password", () -> password);
        properties.add("spring.datasource.hikari.schema", () -> SCHEMA);
        properties.add("spring.flyway.url", () -> isolated);
        properties.add("spring.flyway.user", () -> username);
        properties.add("spring.flyway.password", () -> password);
        properties.add("spring.flyway.schemas", () -> SCHEMA);
        properties.add("spring.flyway.default-schema", () -> SCHEMA);
    }

    @BeforeEach
    void setup() {
        assertThat(jdbc.queryForObject("SELECT current_schema()", String.class)).isEqualTo(SCHEMA);
        currentTime = NOW;
        user = account();
        player = character(user);
    }

    @AfterAll
    void cleanup() {
        assertThat(jdbc.queryForObject("SELECT current_schema()", String.class)).isEqualTo(SCHEMA);
        assertThat(SCHEMA).matches("moderation_test_[0-9a-f]{32}");
        jdbc.execute("DROP SCHEMA " + SCHEMA + " CASCADE");
    }

    @Test
    void rejectedChatSurvivesBusinessRollbackAndFifthHitMutesBothChannels() {
        long sect = jdbc.queryForObject("INSERT INTO sects(name,leader_id) VALUES ('青云宗',?) RETURNING id", Long.class, player);
        jdbc.update("INSERT INTO sect_members(sect_id,player_id,role) VALUES (?,?,'LEADER')", sect, player);
        var outer = new TransactionTemplate(transactions);
        for (int i = 0; i < 5; i++) {
            String channel = i == 4 ? "SECT" : "WORLD";
            reject(40020, () -> outer.executeWithoutResult(status -> {
                jdbc.update("UPDATE players SET exp=100 WHERE id=?", player);
                send(player, channel, "😀".repeat(201) + "加 Ｖ");
            }));
            assertThat(audits(player)).isEqualTo(i + 1);
            if (i < 4) assertThat(mutedUntil()).isNull();
        }
        assertThat(mutedUntil().toInstant()).isEqualTo(NOW.plusSeconds(600));
        assertThat(jdbc.queryForObject("SELECT exp FROM players WHERE id=?", Long.class, player)).isZero();
        assertThat(jdbc.queryForObject("SELECT content_excerpt FROM moderation_logs WHERE scene='SECT_CHAT' AND player_id=?",
                String.class, player)).isEqualTo("😀".repeat(200));
        currentTime = NOW.plusMillis(599999);
        for (String channel : new String[]{"WORLD", "SECT"}) {
            assertThat(reject(40320, () -> send(player, channel, "道友好")).getMessage()).contains("剩余 1 秒");
        }
        assertThat(audits(player)).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM chat_messages WHERE sender_id=?", Integer.class, player)).isZero();
        currentTime = NOW.plusSeconds(600);
        send(player, "WORLD", "击杀赤炎妖兽 ＨＰ+3");
        assertThat(jdbc.queryForObject("SELECT content FROM chat_messages WHERE sender_id=?", String.class, player))
                .isEqualTo("击杀赤炎妖兽 ＨＰ+3");
    }

    @Test
    void windowExcludesHitsExactlyTenMinutesOld() {
        for (int i = 0; i < 4; i++) reject(40020, () -> send(player, "WORLD", "外挂"));
        currentTime = NOW.plusSeconds(600);
        reject(40020, () -> send(player, "WORLD", "xxx点com"));
        assertThat(mutedUntil()).isNull();
    }

    @Test
    void accountOnlyViolationsDoNotPenalizeTheGmTarget() {
        long actor = account();
        jdbc.update("UPDATE users SET role='GM' WHERE id=?", actor);
        try (var login = mockStatic(StpUtil.class)) {
            login.when(StpUtil::getLoginIdAsLong).thenReturn(actor);
            reject(40020, () -> players.create("刷单", "actor_cultivator_cyan"));
            reject(40020, () -> gm.playerSect(new GmPlayerSectRequest(player, "私服", "宗主")));
            reject(40020, () -> gm.playerSect(new GmPlayerSectRequest(player, "青云宗", "加微")));
        }
        assertThat(jdbc.queryForList("SELECT scene FROM moderation_logs WHERE user_id=? AND player_id IS NULL ORDER BY id",
                String.class, actor)).containsExactly("DAO_NAME", "GM_SECT_NAME", "GM_SECT_TITLE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM players WHERE user_id=?", Integer.class, actor)).isZero();
        assertThat(jdbc.queryForObject("SELECT sect_name FROM players WHERE id=?", String.class, player)).isEqualTo("散修");
        assertThat(audits(player)).isZero();
    }

    @Test
    void bothBusinessConnectionsCanRejectWhileHoldingPlayerLocks() throws Exception {
        var ready = new CountDownLatch(2);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> rejectWhileLocked(player, ready));
            var second = workers.submit(() -> rejectWhileLocked(character(account()), ready));
            first.get(12, TimeUnit.SECONDS);
            second.get(12, TimeUnit.SECONDS);
        }
    }

    private void rejectWhileLocked(long id, CountDownLatch ready) {
        reject(40020, () -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
            jdbc.queryForObject("SELECT id FROM players WHERE id=? FOR UPDATE", Long.class, id);
            ready.countDown();
            try {
                assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError(interrupted);
            }
            send(id, "WORLD", "w w w . xxx . com");
        }));
        assertThat(audits(id)).isOne();
    }

    private long account() {
        return jdbc.queryForObject("INSERT INTO users(username,password_hash) VALUES (?, 'test') RETURNING id",
                Long.class, "mod_" + UUID.randomUUID().toString().substring(0, 12));
    }

    private long character(long id) {
        return jdbc.queryForObject("""
                INSERT INTO players(user_id,dao_name,spirit_root,realm_code,hp,max_hp,mp,max_mp,atk,def,spd,idle_region_code)
                VALUES (?,?,'WIND','LIANQI_1',100,100,60,60,10,5,3,'wild_bluestone') RETURNING id
                """, Long.class, id, "青云" + id);
    }

    private void send(long id, String channel, String content) {
        chat.send(id, json.createObjectNode().put("channel", channel).put("content", content));
    }

    private int audits(long id) {
        return jdbc.queryForObject("SELECT count(*) FROM moderation_logs WHERE player_id=?", Integer.class, id);
    }

    private Timestamp mutedUntil() {
        return jdbc.queryForObject("SELECT muted_until FROM players WHERE id=?", Timestamp.class, player);
    }

    private BusinessException reject(int code, Runnable operation) {
        var error = catchThrowableOfType(BusinessException.class, operation::run);
        assertThat(error).isNotNull();
        assertThat(error.getCode()).isEqualTo(code);
        return error;
    }
}
