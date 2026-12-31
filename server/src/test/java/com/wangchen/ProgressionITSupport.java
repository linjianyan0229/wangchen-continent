package com.wangchen;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.battle.BattleRoll;
import com.wangchen.chat.SystemMessageService;
import com.wangchen.common.TimeProvider;
import com.wangchen.dungeon.SoloDungeonService;
import com.wangchen.idle.IdleService;
import com.wangchen.idle.StaminaSettings;
import com.wangchen.forge.ForgeService;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.item.ItemGrantService;
import com.wangchen.mail.MailService;
import com.wangchen.player.PlayerAccess;
import com.wangchen.player.PlayerStatCalculator;
import com.wangchen.sect.SectBossBattle;
import com.wangchen.sect.SectSupport;
import com.wangchen.sect.SectWeeklyService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.annotation.Transactional;

import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.mock;

@SpringJUnitConfig(ProgressionITSupport.Config.class)
@Transactional
public abstract class ProgressionITSupport {
    @Autowired protected JdbcTemplate jdbc;
    protected long playerId;
    private long userId;

    @BeforeEach
    void player() {
        userId = jdbc.queryForObject("INSERT INTO users(username,password_hash) VALUES ('progress','fixture') RETURNING id", Long.class);
        playerId = jdbc.queryForObject("""
                INSERT INTO players(user_id,dao_name,spirit_root,realm_code,realm_order,spirit_stones,
                                    hp,max_hp,mp,max_mp,atk,def,spd,idle_region_code)
                VALUES (?,'试炼','WOOD','LIANQI_1',1,100000,100,120,80,80,10000,8,12,'wild_bluestone') RETURNING id
                """, Long.class, userId);
    }

    protected MockedStatic<StpUtil> login() {
        var auth = mockStatic(StpUtil.class);
        auth.when(StpUtil::getLoginIdAsLong).thenReturn(userId);
        return auth;
    }

    // Only the progression tests should load this schema and its fixed clock.
    @TestConfiguration
    @EnableTransactionManagement
    @Import({PlayerAccess.class, PlayerStatCalculator.class, GameDataRegistry.class, ItemGrantService.class,
            MailService.class, SystemMessageService.class, SectSupport.class, BattleRoll.class,
            SectBossBattle.class, SectWeeklyService.class, ForgeService.class,
            com.wangchen.battle.BattleSnapshotSimulator.class, com.wangchen.tower.TowerService.class,
            com.wangchen.duel.DuelService.class, com.wangchen.sect.SectSermonService.class,
            com.wangchen.item.ItemService.class, SoloDungeonService.class, StaminaSettings.class})
    static class Config implements DisposableBean {
        private final String schema = "progress_it_" + UUID.randomUUID().toString().replace("-", "");
        private JdbcTemplate base;

        @Bean IdleService idleService() { return mock(IdleService.class); }

        @Bean DataSource source() {
            String url = System.getenv().getOrDefault("TEST_DATABASE_URL", "jdbc:postgresql://127.0.0.1:55432/wangchen_test");
            if (!url.matches("jdbc:postgresql://[a-zA-Z0-9.:-]+/[a-zA-Z0-9_]+_test"))
                throw new IllegalArgumentException("Expected a plain PostgreSQL _test URL");
            String user = System.getenv().getOrDefault("TEST_DATABASE_USERNAME", "wangchen");
            String password = System.getenv("TEST_DATABASE_PASSWORD");
            var source = new DriverManagerDataSource(url, user, password);
            var check = new JdbcTemplate(source);
            if (!check.queryForObject("SELECT current_database()", String.class).endsWith("_test"))
                throw new IllegalStateException("Database must end in _test");
            base = check;
            Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema).load().migrate();
            return new DriverManagerDataSource(url + "?currentSchema=" + schema, user, password);
        }

        @Override public void destroy() {
            if (base != null) base.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }

        @Bean DataSourceTransactionManager transactions(DataSource source) { return new DataSourceTransactionManager(source); }
        @Bean JdbcTemplate jdbc(DataSource source) { return new JdbcTemplate(source); }
        @Bean ObjectMapper json() { return new ObjectMapper(); }
        @Bean TimeProvider time() {
            return new TimeProvider(Clock.fixed(Instant.parse("2026-12-21T08:00:00Z"), ZoneOffset.UTC));
        }
    }
}
