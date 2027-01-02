package com.wangchen.skill;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.idle.IdleResult;
import com.wangchen.idle.IdleService;
import com.wangchen.player.PlayerAccess;
import com.wangchen.player.PlayerEntity;
import com.wangchen.player.PlayerMapper;
import com.wangchen.player.PlayerStatCalculator;
import java.net.URI;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/** Real PostgreSQL and Spring transaction proxies; owns one disposable _test schema. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SkillServiceIT {
    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");
    private final AtomicReference<Instant> now = new AtomicReference<>(NOW);
    private JdbcTemplate rootJdbc;
    private JdbcTemplate jdbc;
    private DataSource dataSource;
    private String schema;
    private GameDataRegistry gameData;
    private PlayerStatCalculator stats;
    private IdleService idle;
    private SkillService service;
    private long userId;
    private long playerId;

    @BeforeAll
    void initializeIsolatedSchemaAndTransactionalServices() {
        String password = System.getenv("TEST_DATABASE_PASSWORD");
        assumeTrue(password != null && !password.isBlank(), "Set TEST_DATABASE_PASSWORD for PostgreSQL skill tests");
        String suppliedUrl = System.getenv("TEST_DATABASE_URL");
        String url = suppliedUrl == null || suppliedUrl.isBlank()
                ? "jdbc:postgresql://127.0.0.1:55432/wangchen_test" : suppliedUrl;
        requireTestDatabase(url);
        String suppliedUser = System.getenv("TEST_DATABASE_USERNAME");
        String username = suppliedUser == null || suppliedUser.isBlank() ? "wangchen" : suppliedUser;
        DriverManagerDataSource root = new DriverManagerDataSource(url, username, password);
        rootJdbc = new JdbcTemplate(root);
        rootJdbc.execute((ConnectionCallback<Void>) connection -> {
            requireTestDatabase(connection.getMetaData().getURL());
            if (!connection.getCatalog().matches("[A-Za-z0-9_]+_test")) {
                throw new IllegalStateException("Skill tests require an actual _test database");
            }
            return null;
        });
        schema = "skill_test_" + UUID.randomUUID().toString().replace("-", "");
        rootJdbc.execute("CREATE SCHEMA " + schema);
        dataSource = new DelegatingDataSource(root) {
            @Override
            public Connection getConnection() throws SQLException {
                Connection connection = super.getConnection();
                connection.setSchema(schema);
                return connection;
            }
        };
        Flyway.configure().dataSource(dataSource).schemas(schema).defaultSchema(schema)
                .locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(dataSource);
        gameData = new GameDataRegistry(new ObjectMapper(), new DefaultResourceLoader());
        gameData.initialize();
        stats = new PlayerStatCalculator(jdbc, gameData, new ObjectMapper());
        PlayerMapper players = mock(PlayerMapper.class);
        when(players.selectByUserId(anyLong())).thenAnswer(invocation -> {
            List<Long> ids = jdbc.queryForList("SELECT id FROM players WHERE user_id = ?", Long.class,
                    invocation.getArgument(0, Long.class));
            if (ids.isEmpty()) return null;
            PlayerEntity identity = new PlayerEntity();
            identity.setId(ids.getFirst());
            return identity;
        });
        TimeProvider time = mock(TimeProvider.class);
        when(time.now()).thenAnswer(invocation -> now.get());
        idle = transactional(new IdleService(players, jdbc, gameData, time, new CultivationEffects(jdbc, gameData)));
        service = transactional(new SkillService(new PlayerAccess(jdbc), jdbc, gameData, idle, stats));
    }

    @BeforeEach
    void createFreshPlayerAndLearnedSkills() {
        now.set(NOW);
        userId = createUser();
        playerId = createPlayer(userId);
        learn(playerId, "cult_basic_breath", true, null);
        learn(playerId, "cult_azure_cloud", false, null);
        learn(playerId, "skill_sword_qi", false, 1);
        learn(playerId, "skill_qi_shield", false, 2);
        learn(playerId, "skill_thunder", false, null);
    }

    @AfterAll
    void removeOnlyTheOwnedSchema() {
        if (rootJdbc != null && schema != null) {
            assertThat(schema).matches("skill_test_[a-f0-9]{32}");
            rootJdbc.execute("DROP SCHEMA " + schema + " CASCADE");
        }
    }

    @Test
    void mainSwitchSettlesOldBonusThenNextIntervalUsesNewBonusWithoutHealing() {
        int hp = (Integer) player().get("hp");
        int mp = (Integer) player().get("mp");
        assertThat(authenticated(() -> service.switchMain("cult_azure_cloud"))).containsKey("message");
        assertThat(player().get("exp")).isEqualTo(136L); // floor(1000 * .12 * 1.05) + 10
        assertThat(player().get("spirit_stones")).isEqualTo(35L);
        assertThat(player().get("hp")).isEqualTo(hp);
        assertThat(player().get("mp")).isEqualTo(mp);
        int baseMp = gameData.require("realms", "LIANQI_3").path("baseStats").path("maxMp").asInt();
        assertThat(player().get("max_mp")).isEqualTo(baseMp + 20);
        assertThat(main()).containsExactly("cult_azure_cloud");
        now.set(NOW.plusSeconds(1_000));
        IdleResult next = authenticated(idle::settle);
        assertThat(next.rewards()).isEqualTo(new IdleResult.Rewards(134, 15));
        assertThat(next.exp()).isEqualTo(270L);
        assertThat(next.idleExpPerSec()).isEqualByComparingTo("0.1344");
        assertThat(audits()).hasSize(2);
    }

    @Test
    void switchingMainRetainsBothFractionsWhenTheRateChanges() {
        jdbc.update("UPDATE players SET idle_settled_at=? WHERE id=?", Timestamp.from(NOW.minusSeconds(34)), playerId);
        authenticated(() -> service.switchMain("cult_azure_cloud"));
        assertThat(player()).containsEntry("exp", 14L).containsEntry("spirit_stones", 20L);
        now.set(NOW.plusSeconds(36));
        IdleResult next = authenticated(idle::settle);
        assertThat(next.rewards()).isEqualTo(new IdleResult.Rewards(5, 1));
        assertThat(next.idleExpRemainder()).isEqualByComparingTo(".1224");
        assertThat(next.idleStonesRemainder()).isEqualByComparingTo(".05");
    }

    @Test
    void switchingToSameMainCannotDuplicateSettlement() {
        authenticated(() -> service.switchMain("cult_basic_breath"));
        authenticated(() -> service.switchMain("cult_basic_breath"));
        assertThat(player().get("exp")).isEqualTo(136L);
        assertThat(audits()).hasSize(1);
        assertThat(main()).containsExactly("cult_basic_breath");
    }

    @Test
    void slotMovementReplacementAndNullUnloadNeverConflictWithUniqueIndex() {
        authenticated(() -> service.equipSlot("skill_sword_qi", 2));
        assertThat(slot("skill_sword_qi")).isEqualTo(2);
        assertThat(slot("skill_qi_shield")).isNull();
        authenticated(() -> service.equipSlot("skill_qi_shield", 1));
        assertThat(slot("skill_qi_shield")).isEqualTo(1);
        authenticated(() -> service.equipSlot("skill_sword_qi", 4));
        authenticated(() -> service.equipSlot("skill_sword_qi", 4));
        assertThat(slot("skill_sword_qi")).isEqualTo(4);
        assertThat(slot("skill_qi_shield")).isEqualTo(1);
        authenticated(() -> service.equipSlot("skill_sword_qi", null));
        assertThat(slot("skill_sword_qi")).isNull();
        assertThat(main()).containsExactly("cult_basic_breath");
        assertThat(audits()).isEmpty();
    }

    @Test
    void mainWriteFailureRollsBackSettlementAuditAndOldMain() {
        Map<String, Object> before = player();
        List<Map<String, Object>> skillsBefore = learned();
        jdbc.execute("ALTER TABLE player_skills ADD CONSTRAINT skill_test_reject_main CHECK (player_id <> "
                + playerId + " OR skill_code <> 'cult_azure_cloud' OR NOT is_main_cultivation)");
        try {
            assertThatThrownBy(() -> authenticated(() -> service.switchMain("cult_azure_cloud")))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThat(player()).isEqualTo(before);
            assertThat(learned()).isEqualTo(skillsBefore);
            assertThat(audits()).isEmpty();
        } finally {
            jdbc.execute("ALTER TABLE player_skills DROP CONSTRAINT skill_test_reject_main");
        }
    }

    @Test
    void statRecalculationFailureAlsoRollsBackNewMainAndSettledRewards() {
        Map<String, Object> before = player();
        List<Map<String, Object>> skillsBefore = learned();
        int baseMp = (Integer) before.get("max_mp");
        jdbc.execute("ALTER TABLE players ADD CONSTRAINT skill_test_reject_stats CHECK (id <> "
                + playerId + " OR max_mp <= " + baseMp + ")");
        try {
            assertThatThrownBy(() -> authenticated(() -> service.switchMain("cult_azure_cloud")))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThat(player()).isEqualTo(before);
            assertThat(learned()).isEqualTo(skillsBefore);
            assertThat(audits()).isEmpty();
        } finally {
            jdbc.execute("ALTER TABLE players DROP CONSTRAINT skill_test_reject_stats");
        }
    }

    @Test
    void slotWriteFailureRestoresBothSourceAndOccupiedDestination() {
        List<Map<String, Object>> before = learned();
        Map<String, Object> playerBefore = player();
        jdbc.execute("ALTER TABLE player_skills ADD CONSTRAINT skill_test_reject_slot CHECK (player_id <> "
                + playerId + " OR skill_code <> 'skill_sword_qi' OR combat_slot IS DISTINCT FROM 2)");
        try {
            assertThatThrownBy(() -> authenticated(() -> service.equipSlot("skill_sword_qi", 2)))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThat(learned()).isEqualTo(before);
            assertThat(player()).isEqualTo(playerBefore);
        } finally {
            jdbc.execute("ALTER TABLE player_skills DROP CONSTRAINT skill_test_reject_slot");
        }
    }

    @Test
    void otherPlayersSkillsNeverSatisfyOwnershipOrGetModified() {
        long otherId = createPlayer(createUser());
        learn(otherId, "skill_talisman_heal", false, 3);
        jdbc.update("DELETE FROM player_skills WHERE player_id = ? AND skill_code = 'cult_azure_cloud'", playerId);
        learn(otherId, "cult_azure_cloud", true, null);
        List<Map<String, Object>> otherBefore = jdbc.queryForList(
                "SELECT * FROM player_skills WHERE player_id = ? ORDER BY id", otherId);
        Map<String, Object> before = player();
        assertForbidden(() -> service.switchMain("cult_azure_cloud"));
        assertForbidden(() -> service.equipSlot("skill_talisman_heal", 1));
        assertThat(player()).isEqualTo(before);
        assertThat(jdbc.queryForList("SELECT * FROM player_skills WHERE player_id = ? ORDER BY id", otherId))
                .isEqualTo(otherBefore);
        authenticated(() -> service.equipSlot("skill_sword_qi", 3));
        assertThat(jdbc.queryForList("SELECT * FROM player_skills WHERE player_id = ? ORDER BY id", otherId))
                .isEqualTo(otherBefore);
        assertThat(audits()).isEmpty();
    }

    @Test
    void realmAndTypeRestrictionsAndStarterShieldAreEnforced() {
        jdbc.update("UPDATE players SET realm_order = 1 WHERE id = ?", playerId);
        Map<String, Object> before = player();
        List<Map<String, Object>> skillsBefore = learned();
        assertForbidden(() -> service.switchMain("cult_azure_cloud"));
        assertForbidden(() -> service.equipSlot("skill_thunder", 3));
        assertThatThrownBy(() -> authenticated(() -> service.switchMain("skill_sword_qi")))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> authenticated(() -> service.equipSlot("cult_basic_breath", 1)))
                .isInstanceOf(BusinessException.class);
        for (int slot : new int[]{0, 5}) {
            assertThatThrownBy(() -> authenticated(() -> service.equipSlot("skill_sword_qi", slot)))
                    .isInstanceOf(BusinessException.class);
        }
        assertThat(player()).isEqualTo(before);
        assertThat(learned()).isEqualTo(skillsBefore);
        authenticated(() -> service.equipSlot("skill_qi_shield", 4));
        assertThat(slot("skill_qi_shield")).isEqualTo(4);
        assertThat(audits()).isEmpty();
    }

    @Test
    void disabledMissingAndCharacterlessAccountsCannotMutate() {
        Map<String, Object> before = player();
        List<Map<String, Object>> skillsBefore = learned();
        jdbc.update("UPDATE users SET status = 0 WHERE id = ?", userId);
        assertForbidden(() -> service.switchMain("cult_azure_cloud"));
        assertForbidden(() -> service.equipSlot("skill_sword_qi", null));
        long noCharacter = createUser();
        assertThatThrownBy(() -> authenticatedAs(noCharacter, () -> service.equipSlot("skill_sword_qi", 1)))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getCode()).isEqualTo(404));
        assertThatThrownBy(() -> authenticatedAs(Long.MAX_VALUE, () -> service.switchMain("cult_azure_cloud")))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getCode()).isEqualTo(401));
        assertThat(player()).isEqualTo(before);
        assertThat(learned()).isEqualTo(skillsBefore);
        assertThat(audits()).isEmpty();
    }

    @Test
    void battleFlagsRejectBothMainSwitchAndSlotMutation() {
        for (String flag : List.of("inBattle", "battleId", "currentBattleId", "activeBattleId")) {
            jdbc.update("UPDATE players SET flags = jsonb_build_object(?::text, true) WHERE id = ?", flag, playerId);
            Map<String, Object> before = player();
            List<Map<String, Object>> skillsBefore = learned();
            assertThatThrownBy(() -> authenticated(() -> service.switchMain("cult_azure_cloud")))
                    .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getCode()).isEqualTo(409));
            assertThatThrownBy(() -> authenticated(() -> service.equipSlot("skill_sword_qi", null)))
                    .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getCode()).isEqualTo(409));
            assertThat(player()).isEqualTo(before);
            assertThat(learned()).isEqualTo(skillsBefore);
        }
        assertThat(audits()).isEmpty();
    }

    @Test
    void concurrentSlotWritesWaitForPlayerLockAndRemainUnique() throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        PlayerAccess access = new PlayerAccess(jdbc) {
            @Override
            public PlayerEntity lockCurrent() {
                ready.countDown();
                return super.lockCurrent();
            }
        };
        SkillService concurrent = transactional(new SkillService(access, jdbc, gameData, idle, stats));
        var executor = Executors.newFixedThreadPool(2);
        try (Connection blocker = dataSource.getConnection()) {
            blocker.setAutoCommit(false);
            try (var statement = blocker.prepareStatement("SELECT id FROM players WHERE id = ? FOR UPDATE")) {
                statement.setLong(1, playerId);
                try (var rows = statement.executeQuery()) { assertThat(rows.next()).isTrue(); }
            }
            var first = executor.submit(() -> authenticated(() -> concurrent.equipSlot("skill_sword_qi", 4)));
            var second = executor.submit(() -> authenticated(() -> concurrent.equipSlot("skill_qi_shield", 4)));
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> first.get(100, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
            assertThatThrownBy(() -> second.get(100, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
            blocker.commit();
            assertThat(first.get(10, TimeUnit.SECONDS)).containsKey("message");
            assertThat(second.get(10, TimeUnit.SECONDS)).containsKey("message");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM player_skills WHERE player_id = ? AND combat_slot = 4",
                    Long.class, playerId)).isEqualTo(1L);
            assertThat(List.of(slot("skill_sword_qi") == null, slot("skill_qi_shield") == null))
                    .containsExactlyInAnyOrder(true, false);
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    private <T> T transactional(T target) {
        TransactionInterceptor transaction = new TransactionInterceptor();
        transaction.setTransactionManager(new DataSourceTransactionManager(dataSource));
        transaction.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        ProxyFactory proxy = new ProxyFactory(target);
        proxy.setProxyTargetClass(true);
        proxy.addAdvice(transaction);
        @SuppressWarnings("unchecked") T result = (T) proxy.getProxy();
        return result;
    }

    private long createUser() {
        return jdbc.queryForObject("INSERT INTO users (username, password_hash) VALUES (?, 'test-only') RETURNING id",
                Long.class, "skill-" + UUID.randomUUID().toString().substring(0, 12));
    }

    private long createPlayer(long accountId) {
        JsonNode base = gameData.require("realms", "LIANQI_3").path("baseStats");
        return jdbc.queryForObject("""
                INSERT INTO players (user_id, dao_name, spirit_root, realm_code, realm_order,
                    exp, spirit_stones, stamina, max_stamina, stamina_updated_at,
                    hp, max_hp, mp, max_mp, atk, def, spd, idle_region_code, idle_settled_at)
                VALUES (?, ?, 'WOOD', 'LIANQI_3', 3, 10, 20, 40, 100, ?,
                    35, ?, 20, ?, ?, ?, ?, 'wild_bluestone', ?) RETURNING id
                """, Long.class, accountId, "skill-" + UUID.randomUUID().toString().substring(0, 12),
                Timestamp.from(NOW.minusSeconds(650)), base.path("maxHp").asInt(), base.path("maxMp").asInt(),
                base.path("atk").asInt(), base.path("def").asInt(), base.path("spd").asInt(),
                Timestamp.from(NOW.minusSeconds(1_000)));
    }

    private void learn(long ownerId, String code, boolean main, Integer slot) {
        jdbc.update("""
                INSERT INTO player_skills (player_id, skill_code, is_main_cultivation, combat_slot)
                VALUES (?, ?, ?, ?)
                """, ownerId, code, main, slot);
    }

    private <T> T authenticated(Supplier<T> action) { return authenticatedAs(userId, action); }

    private <T> T authenticatedAs(long accountId, Supplier<T> action) {
        try (var login = mockStatic(StpUtil.class)) {
            login.when(StpUtil::getLoginIdAsLong).thenReturn(accountId);
            return action.get();
        }
    }

    private void assertForbidden(Supplier<?> action) {
        assertThatThrownBy(() -> authenticated(action))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getCode()).isEqualTo(403));
    }

    private Map<String, Object> player() { return jdbc.queryForMap("SELECT * FROM players WHERE id = ?", playerId); }

    private List<Map<String, Object>> learned() {
        return jdbc.queryForList("SELECT * FROM player_skills WHERE player_id = ? ORDER BY id", playerId);
    }

    private List<String> main() {
        return jdbc.queryForList("SELECT skill_code FROM player_skills WHERE player_id = ? AND is_main_cultivation",
                String.class, playerId);
    }

    private Integer slot(String code) {
        return jdbc.queryForObject("SELECT combat_slot FROM player_skills WHERE player_id = ? AND skill_code = ?",
                Integer.class, playerId, code);
    }

    private List<Map<String, Object>> audits() {
        return jdbc.queryForList("SELECT * FROM economy_logs WHERE player_id = ? ORDER BY id", playerId);
    }

    private static void requireTestDatabase(String url) {
        if (!url.startsWith("jdbc:postgresql://")) throw new IllegalStateException("Skill tests require a PostgreSQL _test URL");
        URI target = URI.create(url.substring(5));
        if (target.getHost() == null || target.getUserInfo() != null || target.getFragment() != null
                || !target.getPath().matches("/[A-Za-z0-9_]+_test")) {
            throw new IllegalStateException("Skill tests require a database name ending in _test");
        }
    }
}
