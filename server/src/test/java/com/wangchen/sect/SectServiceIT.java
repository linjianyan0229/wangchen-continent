package com.wangchen.sect;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.chat.SystemMessageService;
import com.wangchen.common.BusinessException;
import com.wangchen.common.GlobalExceptionHandler;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.item.ItemGrantService;
import com.wangchen.mail.MailService;
import com.wangchen.moderation.ContentModerationService;
import com.wangchen.player.PlayerAccess;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real V4 constraints, identity sync, mail, moderation and row locks in a private PostgreSQL schema. */
@SpringJUnitConfig(SectServiceIT.Config.class)
class SectServiceIT {
    private static final String SCHEMA = "sect_it_" + UUID.randomUUID().toString().replace("-", "");
    private static final Instant NOW = Instant.parse("2026-12-12T15:59:59Z");
    private static DataSource testDataSource;
    @Autowired JdbcTemplate jdbc;
    @Autowired SectService service;
    @Autowired SectQueries queries;
    @Autowired TransactionTemplate transactions;
    @Autowired TimeProvider time;
    private Account leader, member;
    private record Account(long user, long id) {}

    @BeforeEach
    void setup() {
        when(time.now()).thenReturn(NOW);
        jdbc.execute("TRUNCATE users, economy_logs, moderation_logs CASCADE");
        leader = account("青云");
        member = account("清风");
    }

    @AfterAll
    static void cleanup() {
        if (testDataSource != null) new JdbcTemplate(testDataSource).execute("DROP SCHEMA " + SCHEMA + " CASCADE");
    }

    private Account account(String name) {
        long user = number("INSERT INTO users(username,password_hash) VALUES (?, 'fixture') RETURNING id", name);
        long id = number("""
                INSERT INTO players(user_id, dao_name, spirit_root, realm_code, realm_order, spirit_stones,
                                    hp, max_hp, mp, max_mp, atk, def, spd, idle_region_code)
                VALUES (?, ?, 'WOOD', 'LIANQI_2', 2, 1000, 10, 10, 10, 10, 1, 1, 1, 'wild_bluestone') RETURNING id
                """, user, name);
        return new Account(user, id);
    }

    private long number(String sql, Object... args) { return jdbc.queryForObject(sql, Long.class, args); }

    private <T> T as(Account who, Supplier<T> action) {
        try (var auth = mockStatic(StpUtil.class)) {
            auth.when(StpUtil::getLoginIdAsLong).thenReturn(who.user());
            return action.get();
        }
    }

    private void denied(Account who, int code, Supplier<?> action) {
        assertThatThrownBy(() -> as(who, action)).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getCode()).isEqualTo(code));
    }

    private long create(String mode) { return as(leader, () -> service.create("青云宗", mode, null)).sect().id(); }
    private SectQueries.SectMe me(Account who) { return as(who, queries::me); }
    private void identity(Account who, String name, String title) {
        assertThat(jdbc.queryForMap("SELECT sect_name, sect_title FROM players WHERE id = ?", who.id()))
                .containsEntry("sect_name", name).containsEntry("sect_title", title);
    }

    @Test
    void creationChecksRealmBattleCostUniquenessAndDebitsOnce() {
        jdbc.update("UPDATE players SET realm_order=1 WHERE id=?", leader.id());
        denied(leader, 403, () -> service.create("青云宗", null, null));
        jdbc.update("UPDATE players SET realm_order=2, flags=jsonb_build_object('inBattle',true) WHERE id=?", leader.id());
        denied(leader, 409, () -> service.create("青云宗", null, null));
        jdbc.update("UPDATE players SET flags='{}', spirit_stones=499 WHERE id=?", leader.id());
        denied(leader, 409, () -> service.create("青云宗", null, null));
        jdbc.update("UPDATE players SET spirit_stones=500 WHERE id=?", leader.id());
        denied(leader, 400, () -> service.create("竹", null, null));
        denied(leader, 400, () -> service.create("竹".repeat(13), null, null));
        var created = as(leader, () -> service.create(" 青云宗 ", null, null));
        assertThat(created.spiritStones()).isZero();
        assertThat(created.sect().joinMode()).isEqualTo("APPROVAL");
        assertThat(created.sect().memberCap()).isEqualTo(8);
        assertThat(created.role()).isEqualTo("LEADER");
        identity(leader, "青云宗", "宗主");
        denied(member, 409, () -> service.create("青云宗", null, null));
        denied(leader, 409, () -> service.create("三清宗", null, null));
        assertThat(me(member).spiritStones()).isEqualTo(1000);
        assertThat(number("SELECT count(*) FROM economy_logs WHERE source_type='SECT_CREATE' AND delta_stones=-500")).isOne();
    }

    @Test
    void moderationRejectsEachSurfaceAndLeavesOnlyTheIndependentAudit() {
        denied(leader, 40020, () -> service.create("xxx点com", null, null));
        denied(leader, 40020, () -> service.create("青云宗", null, "xxx点com"));
        assertThat(me(leader).spiritStones()).isEqualTo(1000);
        long id = create("OPEN");
        denied(member, 40020, () -> service.apply(id, "xxx点com"));
        denied(leader, 40020, () -> service.settings("xxx点com", null, null));
        denied(leader, 40020, () -> service.settings("天青宗", null, "xxx点com"));
        assertThat(me(member).sect()).isNull();
        assertThat(me(leader).sect().name()).isEqualTo("青云宗");
        assertThat(jdbc.queryForList("SELECT scene FROM moderation_logs ORDER BY id", String.class))
                .containsExactly("SECT_NAME", "SECT_NOTICE", "SECT_APP", "SECT_NAME", "SECT_NOTICE");
    }

    @Test
    void approvalsArePrivateScopedAndCancelOtherPendingApplications() {
        long id = create("APPROVAL");
        var other = account("明月");
        long elsewhere = as(other, () -> service.create("明月宫", "APPROVAL", null)).sect().id();
        as(member, () -> service.apply(id, "愿求大道"));
        denied(member, 409, () -> service.apply(id, "再次申请"));
        long first = me(leader).applications().getFirst().id();
        denied(other, 409, () -> service.review(first, true));
        as(leader, () -> service.review(first, false));
        assertThat(me(member).pendingSectIds()).isEmpty();
        as(member, () -> service.apply(elsewhere, null));
        as(member, () -> service.apply(id, "再试一次"));
        long second = me(leader).applications().getFirst().id();
        as(leader, () -> service.review(second, true));
        denied(leader, 409, () -> service.review(second, true));
        assertThat(me(other).applications()).isEmpty();
        assertThat(me(member).sect().id()).isEqualTo(id);
        assertThat(number("SELECT count(*) FROM mails WHERE receiver_id=? AND mail_type='SECT_NOTICE'", member.id())).isEqualTo(2);
        assertThat(number("SELECT count(*) FROM sect_applications WHERE status='CANCELLED'")).isOne();
        var third = account("小竹");
        as(third, () -> service.apply(id, "私密留言"));
        assertThat(me(member).applications()).isEmpty();
        long pending = me(leader).applications().getFirst().id();
        denied(member, 403, () -> service.review(pending, true));
        as(leader, () -> service.role(member.id(), "ELDER"));
        assertThat(me(member).applications().getFirst().message()).isEqualTo("私密留言");
        as(member, () -> service.review(pending, true));
        identity(third, "青云宗", "内门弟子");
    }

    @Test
    void checkinRollsBackInsufficientFundsResetsAtShanghaiMidnightAndSurvivesRejoining() {
        long id = create("OPEN");
        as(member, () -> service.apply(id, null));
        jdbc.update("UPDATE players SET spirit_stones=49 WHERE id=?", member.id());
        denied(member, 409, () -> service.checkin("STONES"));
        var free = as(member, () -> service.checkin("FREE"));
        assertThat(free.contribution()).isEqualTo(10);
        assertThat(free.funds()).isEqualTo(15);
        assertThat(free.lastCheckinDate().toString()).isEqualTo("2026-12-12");
        denied(member, 409, () -> service.checkin("FREE"));
        jdbc.update("UPDATE players SET spirit_stones=50 WHERE id=?", member.id());
        when(time.now()).thenReturn(NOW.plusSeconds(1));
        var paid = as(member, () -> service.checkin("STONES"));
        assertThat(paid.funds()).isEqualTo(75);
        assertThat(paid.spiritStones()).isZero();
        assertThat(paid.exp()).isEqualTo(50);
        assertThat(paid.contribution()).isEqualTo(55);
        as(member, service::leave);
        identity(member, "散修", "无门无派");
        assertThat(as(member, () -> service.apply(id, null)).checkedInToday()).isTrue();
        denied(member, 409, () -> service.checkin("FREE"));
        assertThat(number("SELECT count(*) FROM economy_logs WHERE source_type='SECT_CHECKIN'")).isEqualTo(2);
    }

    @Test
    void upgradeUsesCostsCapsAndBonusesAndStopsAtLevelFive() {
        long id = create("OPEN");
        as(member, () -> service.apply(id, null));
        denied(member, 403, service::upgradeVein);
        denied(leader, 409, service::upgradeVein);
        as(leader, () -> service.role(member.id(), "ELDER"));
        jdbc.update("UPDATE sects SET funds=8100 WHERE id=?", id);
        int[] caps = {12,16,20,25};
        long[] balances = {7700,6700,4500,0};
        for (int level = 2; level <= 5; level++) {
            var state = as(member, service::upgradeVein);
            assertThat(state.funds()).isEqualTo(balances[level - 2]);
            assertThat(state.sect().memberCap()).isEqualTo(caps[level - 2]);
            assertThat(state.sect().level()).isEqualTo(level);
            assertThat(state.sect().spiritVeinLevel()).isEqualTo(level);
            assertThat(state.sect().expPercent()).isEqualTo(level * 4);
            assertThat(state.sect().recoveryPercent()).isEqualTo(level * 10);
        }
        denied(leader, 409, service::upgradeVein);
        assertThat(me(leader).sect().nextUpgradeCost()).isNull();
    }

    @Test
    void saintKeepsCertificationAcrossSectChanges() {
        long id = create("OPEN");
        jdbc.update("UPDATE players SET alchemy_rank='GRANDMASTER_ALCHEMIST' WHERE id=?", member.id());
        as(member, () -> service.apply(id, null));
        as(leader, () -> service.role(member.id(), "ELDER"));
        as(leader, () -> service.settings("云海宗", "OPEN", null));
        identity(member, "云海宗", "长老·丹圣");
        as(member, service::leave);
        identity(member, "散修", "散修 - 丹圣");
    }

    @Test
    void roleLimitsTransferRenamingRemovalAndDisbandSyncEveryAffectedIdentity() {
        long id = create("OPEN");
        var second = account("月白");
        var third = account("山岚");
        jdbc.update("UPDATE players SET alchemy_rank='JUNIOR_ALCHEMIST' WHERE id=?", member.id());
        for (var who : List.of(member, second, third)) as(who, () -> service.apply(id, null));
        denied(leader, 409, service::leave);
        as(leader, () -> service.role(member.id(), "ELDER"));
        as(leader, () -> service.role(second.id(), "ELDER"));
        denied(leader, 409, () -> service.role(third.id(), "ELDER"));
        denied(member, 403, () -> service.kick(second.id()));
        denied(member, 403, () -> service.kick(leader.id()));
        denied(member, 403, () -> service.settings("越权改名", null, null));
        as(member, () -> service.kick(third.id()));
        identity(third, "散修", "无门无派");
        as(leader, () -> service.role(second.id(), "DISCIPLE"));
        as(leader, () -> service.role(member.id(), "LEADER"));
        assertThat(me(leader).role()).isEqualTo("ELDER");
        denied(leader, 403, service::disband);
        as(member, () -> service.settings("望尘宗", "APPROVAL", "大道可期"));
        identity(member, "望尘宗", "宗主·初级炼丹师");
        identity(leader, "望尘宗", "长老");
        identity(second, "望尘宗", "内门弟子");
        as(third, () -> service.apply(id, null));
        assertThat(as(member, service::disband).sect()).isNull();
        assertThat(number("SELECT count(*) FROM sect_applications")).isZero();
        assertThat(number("SELECT count(*) FROM sect_members")).isZero();
        identity(member, "散修", "散修 - 初级炼丹师");
        identity(leader, "散修", "无门无派");
    }

    @Test
    void lastSeatIsSerializedAndCannotBeOverfilledByAnOlderApplication() throws Exception {
        long id = create("APPROVAL");
        as(member, () -> service.apply(id, null));
        long app = me(leader).applications().getFirst().id();
        as(leader, () -> service.settings(null, "OPEN", null));
        for (int i = 0; i < 6; i++) as(account("同门" + i), () -> service.apply(id, null));
        var a = account("东风");
        var b = account("西风");
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> joinRace(a, id, barrier));
            var second = pool.submit(() -> joinRace(b, id, barrier));
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(0, 409);
        }
        denied(leader, 409, () -> service.review(app, true));
        assertThat(me(leader).members()).hasSize(8);
        assertThat(me(member).pendingSectIds()).containsExactly(id);
    }

    private int joinRace(Account who, long id, CyclicBarrier barrier) throws Exception {
        barrier.await(5, TimeUnit.SECONDS);
        try { as(who, () -> service.apply(id, null)); return 0; }
        catch (BusinessException error) { return error.getCode(); }
    }

    @Test
    void lockedMemberReturnsRetryableConflictWithoutPartialRenameOrPromotion() {
        long id = create("OPEN");
        as(member, () -> service.apply(id, null));
        try (var pool = Executors.newSingleThreadExecutor()) {
            transactions.executeWithoutResult(tx -> {
                number("SELECT id FROM players WHERE id=? FOR NO KEY UPDATE", member.id());
                var attempt = pool.submit(() -> {
                    denied(leader, 409, () -> service.settings("天青宗", null, null));
                    denied(leader, 409, () -> service.role(member.id(), "ELDER"));
                    return true;
                });
                try { assertThat(attempt.get(5, TimeUnit.SECONDS)).isTrue(); }
                catch (Exception error) { throw new AssertionError(error); }
            });
        }
        identity(member, "青云宗", "内门弟子");
        assertThat(me(leader).sect().name()).isEqualTo("青云宗");
    }

    @Test
    void httpViewsAndPartialSettingsAreConsistent() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new SectController(service, queries))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        try (var auth = mockStatic(StpUtil.class)) {
            auth.when(StpUtil::getLoginIdAsLong).thenReturn(leader.user());
            mvc.perform(post("/api/sects").contentType(MediaType.APPLICATION_JSON).content("""
                    {"name":"青云宗","joinMode":"OPEN"}
                    """)).andExpect(status().isOk()).andExpect(jsonPath("$.data.role").value("LEADER"));
            mvc.perform(put("/api/sects/me/settings").contentType(MediaType.APPLICATION_JSON).content("""
                    {"notice":"春日论道"}
                    """)).andExpect(jsonPath("$.data.sect.joinMode").value("OPEN"));
            mvc.perform(get("/api/sects")).andExpect(jsonPath("$.data.sects[0].leaderName").value("青云"));
            mvc.perform(post("/api/sects/me/applications/1/review").contentType(MediaType.APPLICATION_JSON)
                    .content("{}")).andExpect(status().isBadRequest());
            mvc.perform(delete("/api/sects/me")).andExpect(status().isOk());
            mvc.perform(get("/api/sects/me")).andExpect(jsonPath("$.data.members").isEmpty());
        }
    }

    @Configuration
    @EnableTransactionManagement
    @Import({PlayerAccess.class, GameDataRegistry.class, ItemGrantService.class, MailService.class,
            SystemMessageService.class, SectSupport.class, SectService.class, SectQueries.class})
    static class Config {
        @Bean DataSource dataSource() throws Exception {
            String url = System.getenv().getOrDefault("TEST_DATABASE_URL", "jdbc:postgresql://127.0.0.1:55432/wangchen_test");
            if (!url.startsWith("jdbc:postgresql://")) throw new IllegalStateException("Expected PostgreSQL _test URL");
            URI target = URI.create(url.substring(5));
            if (target.getHost() == null || target.getUserInfo() != null || target.getFragment() != null
                    || target.getQuery() != null || !target.getPath().matches("/[A-Za-z0-9_]+_test")) {
                throw new IllegalStateException("Integration tests require a plain PostgreSQL _test URL");
            }
            String password = System.getenv("TEST_DATABASE_PASSWORD");
            if (password == null || password.isBlank()) throw new IllegalStateException("TEST_DATABASE_PASSWORD required");
            String username = System.getenv().getOrDefault("TEST_DATABASE_USERNAME", "wangchen");
            DriverManagerDataSource base = new DriverManagerDataSource(url, username, password);
            try (var connection = base.getConnection(); var statement = connection.createStatement();
                 var rows = statement.executeQuery("SELECT current_database()")) {
                if (!rows.next() || !rows.getString(1).matches("[A-Za-z0-9_]+_test")) {
                    throw new IllegalStateException("Actual database must end in _test");
                }
            }
            Flyway.configure().dataSource(base).schemas(SCHEMA).defaultSchema(SCHEMA).load().migrate();
            testDataSource = new DriverManagerDataSource(url + "?currentSchema=" + SCHEMA, username, password);
            return testDataSource;
        }
        @Bean JdbcTemplate jdbc(DataSource source) { return new JdbcTemplate(source); }
        @Bean DataSourceTransactionManager transactionManager(DataSource source) { return new DataSourceTransactionManager(source); }
        @Bean TransactionTemplate transactions(DataSourceTransactionManager manager) { return new TransactionTemplate(manager); }
        @Bean ObjectMapper mapper() { return new ObjectMapper(); }
        @Bean TimeProvider time() { return mock(TimeProvider.class); }
        @Bean ContentModerationService moderation(JdbcTemplate jdbc, TimeProvider time) {
            return new ContentModerationService(jdbc, time);
        }
    }
}
