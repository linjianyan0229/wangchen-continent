package com.wangchen.ranking;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import java.net.URI;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import com.wangchen.common.BusinessException;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.time.Instant;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import java.util.UUID;
import java.util.function.Supplier;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.mockStatic;

/** Actual PostgreSQL window ordering in a private schema; never uses the gameplay database. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RankingServiceIT {
    private static final Instant NOW = Instant.parse("2026-12-11T00:00:00Z");
    private JdbcTemplate root;
    private JdbcTemplate jdbc;
    private final TimeProvider time = mock(TimeProvider.class);
    private RankingService service;
    private String schema;

    @BeforeAll
    void initialize() {
        String password = System.getenv("TEST_DATABASE_PASSWORD");
        assumeTrue(password != null && !password.isBlank(), "TEST_DATABASE_PASSWORD required");
        String url = System.getenv().getOrDefault("TEST_DATABASE_URL", "jdbc:postgresql://127.0.0.1:55432/wangchen_test");
        URI target = URI.create(url.substring(5));
        if (!url.startsWith("jdbc:postgresql://") || target.getHost() == null || target.getUserInfo() != null
                || target.getQuery() != null || target.getFragment() != null
                || !target.getPath().matches("/[A-Za-z0-9_]+_test")) throw new IllegalStateException("Expected _test database");
        var source = new DriverManagerDataSource(url,
                System.getenv().getOrDefault("TEST_DATABASE_USERNAME", "wangchen"), password);
        root = new JdbcTemplate(source);
        assertThat(root.queryForObject("SELECT current_database()", String.class)).endsWith("_test");
        schema = "ranking_test_" + UUID.randomUUID().toString().replace("-", "");
        root.execute("CREATE SCHEMA " + schema);
        var isolated = new DelegatingDataSource(source) {
            @Override public Connection getConnection() throws SQLException {
                Connection connection = super.getConnection();
                connection.setSchema(schema);
                return connection;
            }
        };
        Flyway.configure().dataSource(isolated).schemas(schema).defaultSchema(schema).load().migrate();
        jdbc = new JdbcTemplate(isolated);
        var data = new GameDataRegistry(new ObjectMapper(), new DefaultResourceLoader());
        data.initialize();
        var serviceTarget = new RankingService(jdbc, data, time);
        var transaction = new TransactionInterceptor();
        transaction.setTransactionManager(new DataSourceTransactionManager(isolated));
        transaction.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        var proxy = new ProxyFactory(serviceTarget);
        proxy.setProxyTargetClass(true);
        proxy.addAdvice(transaction);
        service = (RankingService) proxy.getProxy();
    }

    @BeforeEach
    void resetOnlyOwnedSchema() {
        when(time.now()).thenReturn(NOW);
        jdbc.update("DELETE FROM fallen_cultivators");
        jdbc.update("DELETE FROM sects");
        jdbc.update("DELETE FROM players");
        jdbc.update("DELETE FROM users");
    }

    @AfterAll
    void cleanup() {
        if (root != null && schema != null) {
            assertThat(schema).matches("ranking_test_[a-f0-9]{32}");
            root.execute("DROP SCHEMA " + schema + " CASCADE");
        }
    }

    @Test
    void realmThenExpThenAscendingIdDetermineRankAndOutsideTopNStillHasExactMyRank() {
        long low = player("LIANQI_1", 1, 119);
        long tiedFirst = player("LIANQI_2", 2, 10);
        long tiedSecond = player("LIANQI_2", 2, 10);
        long mostExp = player("LIANQI_2", 2, 11);
        long higherRealm = player("LIANQI_3", 3, 0);
        RankingResponse response = asPlayer(low, () -> service.ranking(2));
        assertThat(response.updatedAt()).isEqualTo(NOW);
        assertThat(response.totalPlayers()).isEqualTo(5);
        assertThat(response.entries()).extracting(RankingEntry::playerId).containsExactly(higherRealm, mostExp);
        assertThat(response.myRank().rank()).isEqualTo(5);
        assertThat(response.myRank().sectName()).isEqualTo("散修");
        assertThat(response.myRank().sectTitle()).isEqualTo("无门无派");
        RankingResponse all = asPlayer(tiedSecond, () -> service.ranking(100));
        assertThat(all.entries()).extracting(RankingEntry::playerId)
                .containsExactly(higherRealm, mostExp, tiedFirst, tiedSecond, low);
        assertThat(all.entries()).extracting(RankingEntry::rank).containsExactly(1L, 2L, 3L, 4L, 5L);
        assertThat(all.myRank()).isEqualTo(all.entries().get(3));
        assertThat(all.myRank().realmName()).isEqualTo("炼气中期");
    }

    @Test
    void rankBeyondFiftyAndOneHundredAndTotalStayGlobalAndSectUpdatesAppearImmediately() {
        long mine = player("LIANQI_1", 1, 0);
        for (int i = 0; i < 101; i++) player("LIANQI_2", 2, i);
        RankingResponse fifty = asPlayer(mine, () -> service.ranking(50));
        assertThat(fifty.totalPlayers()).isEqualTo(102);
        assertThat(fifty.entries()).hasSize(50);
        assertThat(fifty.myRank().rank()).isEqualTo(102);
        assertThat(asPlayer(mine, () -> service.ranking(1)).entries()).hasSize(1);
        assertThat(asPlayer(mine, () -> service.ranking(100)).entries()).hasSize(100);
        jdbc.update("UPDATE players SET realm_code='LIANQI_3', realm_order=3, sect_name='青云宗', sect_title='长老' WHERE id=?", mine);
        RankingResponse changed = asPlayer(mine, () -> service.ranking(1));
        assertThat(changed.myRank().rank()).isEqualTo(1);
        assertThat(changed.entries()).containsExactly(changed.myRank());
        assertThat(changed.myRank().sectName()).isEqualTo("青云宗");
        assertThat(changed.myRank().sectTitle()).isEqualTo("长老");
        jdbc.update("DELETE FROM players WHERE id <> ?", mine);
        assertThat(asPlayer(mine, () -> service.ranking(50)).totalPlayers()).isEqualTo(1);
    }

    @Test
    void fourBoardsKeepExactRankOutsideLimit() {
        long mine = player("LIANQI_1",1,50), rival = player("LIANQI_2",2,0);
        jdbc.update("UPDATE players SET atk=30 WHERE id=?",rival);
        jdbc.update("INSERT INTO tower_progress(player_id,best_floor,best_reached_at) VALUES (?,30,now()),(?,30,now()-interval '1 hour')",mine,rival);
        long sect = jdbc.queryForObject("INSERT INTO sects(name,leader_id) VALUES('问道',?) RETURNING id",Long.class,rival);
        jdbc.update("INSERT INTO sect_members(sect_id,player_id,contribution,lifetime_contribution) VALUES(?,?,0,123),(?,?,40,40)",sect,rival,sect,mine);
        for (String type : List.of("REALM","POWER","TOWER","CONTRIBUTION")) {
            var board = asPlayer(mine, () -> service.ranking(type,1));
            assertThat(board.myRank().rank()).as(type).isEqualTo(2);
            assertThat(board.entries()).extracting(RankingEntry::playerId).containsExactly(rival);
            assertThat(board.entries().getFirst().metricValue()).isEqualTo(switch(type) {
                case "POWER" -> 196L;
                case "TOWER" -> 30L;
                case "CONTRIBUTION" -> 123L;
                default -> 0L;
            });
        }
    }

    private long memorial(String name, int order, long exp, int secondsAgo) {
        return jdbc.queryForObject("""
                INSERT INTO fallen_cultivators(dao_name,avatar_code,spirit_root,realm_code,realm_name,
                        realm_order,exp,cause_type,cause_name,region_name,died_at)
                VALUES (?,'actor_cultivator_cyan','WOOD','LIANQI_1','炼气初期',?,?,'BATTLE','妖狼','荒野',?) RETURNING id
                """, Long.class, name, order, exp, Timestamp.from(NOW.minusSeconds(secondsAgo)));
    }

    @Test
    void fallenSupportsStablePaginationByTimeAndRealm() {
        long me = player("LIANQI_1", 1, 0);
        long a = memorial("故人甲", 6, 900, 20);
        long b = memorial("故人乙", 6, 901, 40);
        long c = memorial("故人丙", 1, 903, 20);
        var latest = asPlayer(me, () -> service.fallen("LATEST", 1, 2));
        assertThat(latest.totalFallen()).isEqualTo(3);
        assertThat(latest.entries()).extracting(RankingService.FallenEntry::id).containsExactly(c, a);
        assertThat(asPlayer(me, () -> service.fallen("LATEST", 2, 2)).entries())
                .extracting(RankingService.FallenEntry::id).containsExactly(b);
        assertThat(asPlayer(me, () -> service.fallen("REALM", 1, 20)).entries())
                .extracting(RankingService.FallenEntry::id).containsExactly(b, a, c);
    }

    @Test
    void incenseResetsAtBeijingMidnightAndPersistsAfterDonorDeletion() {
        long me = player("LIANQI_1", 1, 0), id = memorial("故人甲", 3, 10, 5);
        when(time.now()).thenReturn(Instant.parse("2026-12-11T15:59:59Z"));
        var first = asPlayer(me, () -> service.tribute(id));
        assertThat(first.tributeCount()).isOne();
        assertThat(first.message()).contains("故人甲");
        assertThatThrownBy(() -> asPlayer(me, () -> service.tribute(id)))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getCode()).isEqualTo(409));
        assertThat(asPlayer(me, () -> service.fallen("LATEST", 1, 20)).entries().getFirst().tributedToday()).isTrue();
        when(time.now()).thenReturn(Instant.parse("2026-12-11T16:00:00Z"));
        assertThat(asPlayer(me, () -> service.fallen("LATEST", 1, 20)).entries().getFirst().tributedToday()).isFalse();
        assertThat(asPlayer(me, () -> service.tribute(id)).tributeCount()).isEqualTo(2);
        jdbc.update("DELETE FROM players WHERE id=?", me);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM fallen_tributes", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT tribute_count FROM fallen_cultivators WHERE id=?", Integer.class, id)).isEqualTo(2);
    }

    @Test
    void concurrentIncenseCountsEachDonorExactlyOnce() throws Exception {
        long a = player("LIANQI_1", 1, 0), b = player("LIANQI_1", 1, 0), id = memorial("故人乙", 3, 20, 1);
        var ready = new CyclicBarrier(4);
        try (var pool = Executors.newFixedThreadPool(4)) {
            var tasks = List.of(a, a, b, b).stream().map(donor -> pool.submit(() -> {
                ready.await(10, TimeUnit.SECONDS);
                try { return asPlayer(donor, () -> service.tribute(id)).tributeCount(); }
                catch (BusinessException e) { return e.getCode(); }
            })).toList();
            var results = new java.util.ArrayList<Integer>();
            for (var task : tasks) results.add(task.get(20, TimeUnit.SECONDS));
            assertThat(results).containsExactlyInAnyOrder(1, 2, 409, 409);
        }
        assertThat(jdbc.queryForObject("SELECT tribute_count FROM fallen_cultivators WHERE id=?", Integer.class, id)).isEqualTo(2);
    }

    private long player(String realm, int order, long exp) {
        String name = "rk" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        long user = jdbc.queryForObject("INSERT INTO users(username,password_hash) VALUES (?,'test') RETURNING id", Long.class, name);
        return jdbc.queryForObject("""
                INSERT INTO players(user_id,dao_name,spirit_root,realm_code,realm_order,exp,
                    stamina_updated_at,hp,max_hp,mp,max_mp,atk,def,spd,idle_region_code,idle_settled_at)
                VALUES (?,?,'WOOD',?,?,?, ?,100,100,50,50,10,5,10,'wild_bluestone',?) RETURNING id
                """, Long.class, user, name, realm, order, exp, Timestamp.from(NOW), Timestamp.from(NOW));
    }

    private <T> T asPlayer(long playerId, Supplier<T> work) {
        long userId = jdbc.queryForObject("SELECT user_id FROM players WHERE id=?", Long.class, playerId);
        try (var login = mockStatic(StpUtil.class)) {
            login.when(StpUtil::getLoginIdAsLong).thenReturn(userId);
            return work.get();
        }
    }
}
