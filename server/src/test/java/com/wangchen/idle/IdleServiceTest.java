package com.wangchen.idle;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.player.PlayerEntity;
import com.wangchen.player.PlayerMapper;
import com.wangchen.skill.CultivationEffects;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.mockito.MockedStatic;

/** Direct service tests: no Spring Boot context, HTTP server or database required. */
class IdleServiceTest {
    private static final long USER_ID = 7L;
    private static final long PLAYER_ID = 42L;
    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");

    private final PlayerMapper players = mock(PlayerMapper.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final TimeProvider time = mock(TimeProvider.class);
    private final PlayerEntity stored = new PlayerEntity();
    private final List<Long> loggedStones = new ArrayList<>();
    private final List<String> calls = new ArrayList<>();
    private MockedStatic<StpUtil> login;
    private IdleService service;
    private GameDataRegistry registry;

    @BeforeEach
    void setUp() throws Exception {
        login = mockStatic(StpUtil.class);
        login.when(StpUtil::getLoginIdAsLong).thenReturn(USER_ID);
        when(time.now()).thenAnswer(invocation -> {
            calls.add("now");
            return NOW;
        });
        when(jdbc.queryForList(anyString(), eq(Integer.class), eq(USER_ID))).thenReturn(List.of(1));
        // Deliberately return no balances from the identity lookup. Values must
        // come from the fresh, locked JDBC query, including on repeated calls.
        PlayerEntity identity = new PlayerEntity();
        identity.setId(PLAYER_ID);
        when(players.selectByUserId(USER_ID)).thenReturn(identity);
        stored.setId(PLAYER_ID);
        stored.setUserId(USER_ID);
        stored.setRealmOrder(3);
        stored.setExp(10L);
        stored.setSpiritStones(20L);
        stored.setStamina(40);
        stored.setMaxStamina(100);
        stored.setStaminaUpdatedAt(NOW.minusSeconds(26));
        stored.setIdleRegionCode("wild_bluestone");
        stored.setIdleSettledAt(NOW.minusSeconds(1_000));
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<PlayerEntity>>any(),
                eq(PLAYER_ID), eq(USER_ID))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            assertThat(sql).contains("WHERE id = ? AND user_id = ? FOR UPDATE");
            calls.add("lock");
            ResultSet row = mock(ResultSet.class);
            when(row.getLong("id")).thenReturn(stored.getId());
            when(row.getLong("user_id")).thenReturn(stored.getUserId());
            when(row.getInt("realm_order")).thenReturn(stored.getRealmOrder());
            when(row.getLong("exp")).thenReturn(stored.getExp());
            when(row.getLong("spirit_stones")).thenReturn(stored.getSpiritStones());
            when(row.getInt("stamina")).thenReturn(stored.getStamina());
            when(row.getInt("max_stamina")).thenReturn(stored.getMaxStamina());
            when(row.getTimestamp("stamina_updated_at")).thenReturn(Timestamp.from(stored.getStaminaUpdatedAt()));
            when(row.getString("idle_region_code")).thenReturn(stored.getIdleRegionCode());
            when(row.getTimestamp("idle_settled_at")).thenReturn(Timestamp.from(stored.getIdleSettledAt()));
            when(row.getBigDecimal("idle_exp_remainder")).thenReturn(stored.getIdleExpRemainder());
            when(row.getBigDecimal("idle_stones_remainder")).thenReturn(stored.getIdleStonesRemainder());
            when(row.getTimestamp("exp_buff_started_at")).thenReturn(stored.getExpBuffStartedAt() == null ? null : Timestamp.from(stored.getExpBuffStartedAt()));
            when(row.getTimestamp("exp_buff_until")).thenReturn(stored.getExpBuffUntil() == null ? null : Timestamp.from(stored.getExpBuffUntil()));
            when(row.getBigDecimal("exp_buff_ratio")).thenReturn(stored.getExpBuffRatio());
            RowMapper<PlayerEntity> mapper = invocation.getArgument(1);
            return List.of(mapper.mapRow(row, 0));
        });
        when(jdbc.update(anyString(), any(Object[].class))).thenAnswer(invocation -> {
            Object[] args = invocation.getArguments();
            String sql = (String) args[0];
            if (sql.contains("UPDATE players")) {
                assertThat(sql).contains("version = version + 1", "WHERE id = ? AND user_id = ?");
                assertThat(args[9]).isEqualTo(PLAYER_ID);
                assertThat(args[10]).isEqualTo(USER_ID);
                stored.setExp((Long) args[1]);
                stored.setSpiritStones((Long) args[2]);
                stored.setIdleRegionCode((String) args[3]);
                stored.setIdleSettledAt(((Timestamp) args[4]).toInstant());
                stored.setStamina((Integer) args[5]);
                stored.setStaminaUpdatedAt(((Timestamp) args[6]).toInstant());
                stored.setIdleExpRemainder((BigDecimal) args[7]);
                stored.setIdleStonesRemainder((BigDecimal) args[8]);
                calls.add("update");
            } else {
                assertThat(sql).contains("INSERT INTO economy_logs", "'IDLE'", "'[]'::jsonb");
                assertThat(args[1]).isEqualTo(PLAYER_ID);
                assertThat(args[3]).isEqualTo(Timestamp.from(NOW));
                loggedStones.add((Long) args[2]);
                calls.add("log");
            }
            return 1;
        });
        registry = new GameDataRegistry(new ObjectMapper(), new DefaultResourceLoader());
        registry.initialize();
        service = new IdleService(players, jdbc, registry, time);
    }

    @AfterEach
    void closeLoginMock() {
        login.close();
    }

    @Test
    void capsAtTwelveHoursAndRepeatedSettlementDoesNotGrantAgain() {
        stored.setIdleSettledAt(NOW.minusSeconds(172_800));
        stored.setIdleExpRemainder(new BigDecimal("0.284"));
        stored.setIdleStonesRemainder(new BigDecimal("0.510"));
        IdleResult result = service.settle();

        assertThat(result.deltaSec()).isEqualTo(43_200);
        assertThat(result.maxOfflineSeconds()).isEqualTo(43_200);
        assertThat(result.rewards()).isEqualTo(new IdleResult.Rewards(5_184, 648));
        assertThat(result.exp()).isEqualTo(5_194);
        assertThat(result.spiritStones()).isEqualTo(668);
        assertThat(result.idleSettledAt()).isEqualTo(NOW);
        assertThat(result.stamina()).isEqualTo(42);
        assertThat(result.staminaUpdatedAt()).isEqualTo(NOW.minusSeconds(2));
        assertThat(calls).containsExactly("lock", "now", "update", "log");

        IdleResult repeated = service.settle();
        assertThat(repeated.deltaSec()).isZero();
        assertThat(repeated.rewards()).isEqualTo(new IdleResult.Rewards(0, 0));
        assertThat(repeated.exp()).isEqualTo(result.exp());
        assertThat(repeated.spiritStones()).isEqualTo(result.spiritStones());
        assertThat(repeated.idleExpRemainder()).isEqualByComparingTo("0.284");
        assertThat(repeated.idleStonesRemainder()).isEqualByComparingTo("0.510");
        assertThat(loggedStones).containsExactly(648L);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"-1000,-500,150", "-500,3600,150", "-1,7199,120", "-500,-200,138", "-3000,-1500,120"})
    void incenseOnlyAppliesDuringOverlap(int from, int to, long expected) {
        stored.setExpBuffRatio(new java.math.BigDecimal("0.50"));
        stored.setExpBuffStartedAt(NOW.plusSeconds(from));
        stored.setExpBuffUntil(NOW.plusSeconds(to));
        assertThat(service.settle().rewards()).isEqualTo(new IdleResult.Rewards(expected, 15));
        assertThat(service.settle().rewards().exp()).isZero();
    }

    @Test
    void settlementUsesInjectedRecoveryInterval() {
        service = new IdleService(players, jdbc, registry, time,
                new CultivationEffects(jdbc, registry), new StaminaSettings(7));
        IdleResult result = service.settle();
        assertThat(result.stamina()).isEqualTo(43);
        assertThat(result.staminaUpdatedAt()).isEqualTo(NOW.minusSeconds(5));
    }

    @Test
    void floorsDecimalRewardsAfterMultiplication() {
        stored.setIdleRegionCode("mist_bamboo");
        stored.setIdleSettledAt(NOW.minusSeconds(100));
        IdleResult result = service.settle();
        assertThat(result.rewards()).isEqualTo(new IdleResult.Rewards(19, 2));
        assertThat(result.idleExpPerSec()).isEqualByComparingTo("0.19");
        assertThat(result.idleStonesPerSec()).isEqualByComparingTo("0.022");
        assertThat(result.idleStonesRemainder()).isEqualByComparingTo("0.2");
    }

    @Test
    void subSecondSettlementHasNoRewardsButStillRecoversStamina() {
        stored.setIdleSettledAt(NOW.minusNanos(999_999_999));
        IdleResult result = service.settle();
        assertThat(result.deltaSec()).isZero();
        assertThat(result.rewards()).isEqualTo(new IdleResult.Rewards(0, 0));
        assertThat(result.stamina()).isEqualTo(42);
        assertThat(loggedStones).isEmpty();
    }

    @Test
    void expOnlyRewardsStillCreateAnAuditRow() {
        stored.setIdleSettledAt(NOW.minusSeconds(10));
        assertThat(service.settle().rewards()).isEqualTo(new IdleResult.Rewards(1, 0));
        assertThat(loggedStones).containsExactly(0L);
    }

    @Test
    void switchesAfterSettlingOldRegionAndNextIntervalUsesNewRegion() {
        IdleResult switched = service.switchRegion("mist_bamboo");
        assertThat(switched.settledRegionCode()).isEqualTo("wild_bluestone");
        assertThat(switched.idleRegionCode()).isEqualTo("mist_bamboo");
        assertThat(switched.idleSettledAt()).isEqualTo(NOW);
        assertThat(switched.rewards()).isEqualTo(new IdleResult.Rewards(120, 15));
        assertThat(switched.idleExpPerSec()).isEqualByComparingTo("0.19");
        assertThat(switched.staminaUpdatedAt()).isEqualTo(NOW.minusSeconds(2));

        when(time.now()).thenReturn(NOW.plusSeconds(1_000));
        // Log timestamps after this point are verified by the real-database tests.
        when(jdbc.update(org.mockito.ArgumentMatchers.contains("INSERT INTO economy_logs"),
                any(Object[].class))).thenReturn(1);
        IdleResult next = service.settle();
        assertThat(next.settledRegionCode()).isEqualTo("mist_bamboo");
        assertThat(next.rewards()).isEqualTo(new IdleResult.Rewards(190, 22));
        assertThat(next.exp()).isEqualTo(320);
    }

    @Test
    void rejectsLockedRegionWithoutWritingOrConsumingOldSettlement() {
        Instant settledAt = stored.getIdleSettledAt();
        assertThatThrownBy(() -> service.switchRegion("crimson_ridge"))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getCode()).isEqualTo(403));
        assertThat(stored.getIdleRegionCode()).isEqualTo("wild_bluestone");
        assertThat(stored.getIdleSettledAt()).isEqualTo(settledAt);
        assertThat(calls).containsExactly("lock", "now");
        assertThat(loggedStones).isEmpty();
    }

    @Test
    void rejectsSecretRealmEvenWhenRealmRequirementIsSatisfied() {
        stored.setRealmOrder(7);
        assertThatThrownBy(() -> service.switchRegion("secret_sword_tomb"))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getCode()).isEqualTo(400));
        assertThat(calls).doesNotContain("update", "log");
    }

    @Test
    void rejectsUnknownAndMissingRegionCodes() {
        for (String code : new String[]{null, "", "  ", "missing"}) {
            assertThatThrownBy(() -> service.switchRegion(code)).isInstanceOf(BusinessException.class);
        }
        assertThat(calls).doesNotContain("update", "log");
    }

    @Test
    void rejectsInactiveAccountsBeforeReadingPlayer() {
        when(jdbc.queryForList(anyString(), eq(Integer.class), eq(USER_ID))).thenReturn(List.of(0));
        assertThatThrownBy(service::settle).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getCode()).isEqualTo(403));
        verify(players, never()).selectByUserId(anyLong());
        assertThat(calls).isEmpty();
    }

    @Test
    void rejectsMissingAccountAndCharacter() {
        when(jdbc.queryForList(anyString(), eq(Integer.class), eq(USER_ID))).thenReturn(List.of());
        assertThatThrownBy(service::settle).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getCode()).isEqualTo(401));
        when(jdbc.queryForList(anyString(), eq(Integer.class), eq(USER_ID))).thenReturn(List.of(1));
        when(players.selectByUserId(USER_ID)).thenReturn(null);
        assertThatThrownBy(service::settle).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getCode()).isEqualTo(404));
        assertThat(calls).isEmpty();
    }

    @Test
    void rejectsClockRollbackWithoutResettingTimestamp() {
        stored.setIdleSettledAt(NOW.plusSeconds(10));
        assertThatThrownBy(service::settle).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getCode()).isEqualTo(409));
        assertThat(stored.getIdleSettledAt()).isEqualTo(NOW.plusSeconds(10));
        assertThat(calls).doesNotContain("update", "log");
    }

    @Test
    void overflowingBalanceIsRejectedBeforeAnyWrite() {
        stored.setExp(Long.MAX_VALUE);
        assertThatThrownBy(service::settle).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getCode()).isEqualTo(409));
        assertThat(calls).doesNotContain("update", "log");
    }

    @Test
    void cultivationBonusAppliesBeforeRoundingAndOnlyToExperience() {
        CultivationEffects effects = mock(CultivationEffects.class);
        when(effects.idleExpMultiplier(PLAYER_ID)).thenReturn(new java.math.BigDecimal("1.05"));
        service = new IdleService(players, jdbc, registry, time, effects);
        stored.setIdleSettledAt(NOW.minusSeconds(199));
        IdleResult result = service.settle();
        assertThat(result.rewards()).isEqualTo(new IdleResult.Rewards(25, 2));
        assertThat(result.idleExpPerSec()).isEqualByComparingTo("0.126");
        assertThat(result.idleStonesPerSec()).isEqualByComparingTo("0.015");
    }

    @Test
    void regionSwitchUsesCultivationForBothOldRewardAndNewResponseRate() {
        CultivationEffects effects = mock(CultivationEffects.class);
        when(effects.idleExpMultiplier(PLAYER_ID)).thenReturn(new java.math.BigDecimal("1.12"));
        service = new IdleService(players, jdbc, registry, time, effects);
        IdleResult result = service.switchRegion("mist_bamboo");
        assertThat(result.rewards()).isEqualTo(new IdleResult.Rewards(134, 15));
        assertThat(result.idleExpPerSec()).isEqualByComparingTo("0.2128");
        assertThat(result.idleStonesPerSec()).isEqualByComparingTo("0.022");
    }
}
