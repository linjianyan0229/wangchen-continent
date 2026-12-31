package com.wangchen.dungeon;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.battle.BattleSnapshotSimulator;
import com.wangchen.battle.BattleSnapshotSimulator.Replay;
import com.wangchen.chat.SystemMessageService;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.idle.StaminaSettings;
import com.wangchen.item.ItemGrantService;
import com.wangchen.mail.MailService;
import com.wangchen.player.PlayerAccess;
import com.wangchen.player.PlayerEntity;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class SoloDungeonServiceTest {
    private static final String DUNGEON = "solo_sword_trial";
    private static final String PASS = "token_solo_trial_pass";
    private static final long PLAYER_ID = 42L;
    private static final Instant BEIJING_MIDNIGHT = Instant.parse("2026-12-31T16:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2027, 1, 1);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final GameDataRegistry DATA = new GameDataRegistry(JSON, new DefaultResourceLoader());

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final PlayerAccess access = mock(PlayerAccess.class);
    private final BattleSnapshotSimulator battles = mock(BattleSnapshotSimulator.class);
    private final ItemGrantService grants = mock(ItemGrantService.class);
    private final MailService mail = mock(MailService.class);
    private final TimeProvider time = mock(TimeProvider.class);
    private final PlayerEntity player = new PlayerEntity();
    private final SoloDungeonService service = new SoloDungeonService(jdbc, access, DATA, battles,
            new StaminaSettings(12), grants, mail, mock(SystemMessageService.class), JSON, time);

    @BeforeAll static void loadConfig() throws Exception { DATA.initialize(); }

    @BeforeEach void playerReady() {
        player.setId(PLAYER_ID);
        player.setDaoName("试剑");
        player.setRealmOrder(5);
        player.setHp(73);
        player.setMp(19);
        player.setStamina(20);
        player.setMaxStamina(20);
        player.setStaminaUpdatedAt(BEIJING_MIDNIGHT.minusSeconds(1));
        when(access.lockCurrent()).thenReturn(player);
        when(time.now()).thenReturn(BEIJING_MIDNIGHT);
        when(jdbc.queryForObject(startsWith("SELECT COALESCE(SUM(quantity),0)"), eq(Long.class),
                eq(PLAYER_ID), eq(PASS))).thenReturn(0L);
    }

    @Test void newPlayersHaveTwoFreeAttemptsAndCannotSweepBeforeFirstClear() {
        when(access.currentId()).thenReturn(PLAYER_ID);
        assertThat(service.list()).hasSize(3).allSatisfy(status -> {
            assertThat(status.progress().dailyLimit()).isEqualTo(2);
            assertThat(status.progress().dailyAttempts()).isZero();
            assertThat(status.progress().firstCleared()).isFalse();
        });
        assertThatThrownBy(() -> service.sweep(DUNGEON))
                .isInstanceOf(BusinessException.class).hasMessageContaining("首次通关后");
        verify(jdbc, never()).update(anyString(), any(Object[].class));
        verifyNoInteractions(battles, mail, grants);
    }

    @Test void beijingMidnightResetsAttemptsAndExtrasButPreservesRecords() throws SQLException {
        storedProgress(5, 3, TODAY.minusDays(1));
        when(time.now()).thenReturn(BEIJING_MIDNIGHT.minusSeconds(1));
        assertThatThrownBy(() -> service.sweep(DUNGEON))
                .isInstanceOf(BusinessException.class).hasMessageContaining("次数已用完");
        when(time.now()).thenReturn(BEIJING_MIDNIGHT);

        var result = service.sweep(DUNGEON);
        assertThat(result.progress().dailyLimit()).isEqualTo(2);
        assertThat(result.progress().dailyExtra()).isZero();
        assertThat(result.progress().dailyAttempts()).isOne();
        assertThat(result.progress().totalClears()).isEqualTo(9);
        assertThat(result.progress().bestRounds()).isEqualTo(4);
        verify(jdbc).update(startsWith("INSERT INTO solo_dungeon_progress"), eq(PLAYER_ID), eq(DUNGEON),
                eq(true), eq(4), eq(9), eq(1), eq(0), eq(TODAY), eq(Timestamp.from(BEIJING_MIDNIGHT)));
        verifyNoInteractions(battles, mail);
    }

    @Test void thirdExtraUsesOnePassAndFourthCannotConsumeAnother() throws SQLException {
        storedProgress(2, 2, TODAY);
        when(jdbc.queryForObject(startsWith("SELECT COALESCE(SUM(quantity),0)"), eq(Long.class),
                eq(PLAYER_ID), eq(PASS))).thenReturn(1L);
        when(jdbc.query(startsWith("SELECT id,quantity FROM player_items"), ArgumentMatchers.<RowMapper<Object>>any(),
                eq(PLAYER_ID), eq(PASS))).thenAnswer(call -> {
                    ResultSet row = mock(ResultSet.class);
                    when(row.getLong(1)).thenReturn(99L);
                    when(row.getInt(2)).thenReturn(2);
                    RowMapper<?> map = call.getArgument(1);
                    return List.of(map.mapRow(row, 0));
                });
        var result = service.unlockExtra(DUNGEON);
        assertThat(result.dailyExtra()).isEqualTo(3);
        assertThat(result.dailyLimit()).isEqualTo(5);
        assertThat(result.dailyAttempts()).isEqualTo(2);
        assertThat(result.passOwned()).isOne();
        storedProgress(2, 3, TODAY);
        assertThatThrownBy(() -> service.unlockExtra(DUNGEON))
                .isInstanceOf(BusinessException.class).hasMessageContaining("加次已达上限");
        verify(jdbc).update(startsWith("UPDATE player_items SET quantity=quantity-1"),
                eq(Timestamp.from(BEIJING_MIDNIGHT)), eq(99L), eq(PLAYER_ID));
    }

    @Test void defeatStopsAtFirstWaveAndOnlyConsumesStamina() {
        when(battles.againstMonster(eq(player), any(), eq(25))).thenReturn(new Replay(2, 2, List.of()));
        var result = service.challenge(DUNGEON);
        assertThat(result.victory()).isFalse();
        assertThat(result.waves()).hasSize(1);
        assertThat(result.wavesCleared()).isZero();
        assertThat(result.progress().dailyAttempts()).isZero();
        assertThat(result.rewards().items()).isEmpty();
        assertThat(player.getHp()).isEqualTo(73);
        assertThat(player.getMp()).isEqualTo(19);
        verify(jdbc).update(startsWith("UPDATE players SET stamina="), eq(15),
                eq(Timestamp.from(BEIJING_MIDNIGHT)), eq(PLAYER_ID));
        verify(jdbc, never()).update(startsWith("INSERT INTO solo_dungeon_progress"), any(Object[].class));
        verify(jdbc, never()).update(contains("DELETE FROM players"), any(Object[].class));
        verify(jdbc).update(startsWith("INSERT INTO solo_dungeon_logs"), eq(PLAYER_ID), eq(DUNGEON),
                eq(false), eq(false), eq(0), eq(2), anyString(), eq(Timestamp.from(BEIJING_MIDNIGHT)));
        verifyNoInteractions(mail, grants);
    }

    @Test void secondClearDoesNotResendFirstClearMailAndThirdNeedsExtraAttempt() throws SQLException {
        when(battles.againstMonster(eq(player), any(), eq(25))).thenReturn(new Replay(2, 1, List.of()));
        var first = service.challenge(DUNGEON);
        assertThat(first.firstClear()).isTrue();
        assertThat(first.progress().dailyAttempts()).isOne();
        assertThat(first.wavesCleared()).isEqualTo(2);

        storedProgress(1, 0, TODAY);
        var repeat = service.challenge(DUNGEON);
        assertThat(repeat.firstClear()).isFalse();
        assertThat(repeat.progress().dailyAttempts()).isEqualTo(2);
        storedProgress(2, 0, TODAY);
        assertThatThrownBy(() -> service.sweep(DUNGEON))
                .isInstanceOf(BusinessException.class).hasMessageContaining("次数已用完");
        verify(mail).send(eq(PLAYER_ID), eq(MailService.Type.SYSTEM), eq("古剑试炼台首通礼匣"),
                anyString(), argThat(a -> a.spiritStones() == 500 && a.items().stream()
                        .anyMatch(item -> PASS.equals(item.itemCode()) && item.quantity() == 1)));
        verifyNoMoreInteractions(mail);
    }

    private void storedProgress(int attempts, int extra, LocalDate date) throws SQLException {
        ResultSet row = mock(ResultSet.class);
        when(row.getBoolean("first_cleared")).thenReturn(true);
        when(row.getObject("best_rounds", Integer.class)).thenReturn(4);
        when(row.getInt("total_clears")).thenReturn(8);
        when(row.getInt("daily_attempts")).thenReturn(attempts);
        when(row.getInt("daily_extra")).thenReturn(extra);
        when(row.getObject("attempt_date", LocalDate.class)).thenReturn(date);
        when(jdbc.query(startsWith("SELECT * FROM solo_dungeon_progress WHERE player_id=? AND dungeon_code=?"),
                ArgumentMatchers.<RowMapper<Object>>any(), eq(PLAYER_ID), eq(DUNGEON))).thenAnswer(call -> {
                    RowMapper<?> map = call.getArgument(1);
                    return List.of(map.mapRow(row, 0));
                });
    }
}
