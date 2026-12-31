package com.wangchen.dungeon;

import com.wangchen.ProgressionITSupport;
import com.wangchen.common.BusinessException;
import com.wangchen.mail.MailService;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SoloDungeonServiceIT extends ProgressionITSupport {
    private static final String SWORD = "solo_sword_trial";
    private static final String PASS = "token_solo_trial_pass";

    @Autowired SoloDungeonService service;
    @Autowired MailService mail;

    @Test void v15ChallengeFirstClearMailSweepAndPassArePersistedTogether() {
        assertThat(jdbc.queryForObject("SELECT success FROM flyway_schema_history WHERE version='15'", Boolean.class)).isTrue();
        setCombatStats(200, 10000);
        try (var ignored = login()) {
            long before = playerVersion();
            var first = service.challenge(SWORD);
            assertThat(first.victory()).isTrue();
            assertThat(playerVersion()).as("stamina and first-clear reward writes").isEqualTo(before + 2);
            assertThat(first.firstClear()).isTrue();
            assertThat(first.wavesCleared()).isEqualTo(2);
            assertThat(first.waves()).allSatisfy(wave -> {
                assertThat(wave.victory()).isTrue();
                assertThat(wave.battleLog()).hasSize(wave.rounds()).isNotEmpty();
            });
            assertThat(first.rewards().items()).contains(new SoloDungeonService.SoloDungeonDrop("elixir_hp_small", 2),
                    new SoloDungeonService.SoloDungeonDrop("elixir_mp_small", 2));
            var firstMail = mail.list(1).mails().getFirst();
            assertThat(firstMail.title()).isEqualTo("古剑试炼台首通礼匣");
            assertThat(firstMail.attachments().spiritStones()).isEqualTo(500);
            assertThat(firstMail.attachments().items()).anySatisfy(item -> {
                assertThat(item.itemCode()).isEqualTo(PASS);
                assertThat(item.quantity()).isOne();
            });
            assertThatThrownBy(() -> service.sweep(SWORD)).isInstanceOf(BusinessException.class).hasMessageContaining("3 秒");

            allowNextAttempt();
            long beforeSweep = playerVersion();
            var sweep = service.sweep(SWORD);
            assertThat(sweep.victory()).isTrue();
            assertThat(playerVersion()).as("stamina and sweep reward writes").isEqualTo(beforeSweep + 2);
            assertThat(sweep.sweep()).isTrue();
            assertThat(sweep.waves()).isEmpty();
            assertThat(sweep.firstClear()).isFalse();
            assertThat(sweep.progress().bestRounds()).isEqualTo(first.rounds());
            assertThat(sweep.progress().dailyAttempts()).isEqualTo(2);
            assertThat(sweep.progress().totalClears()).isEqualTo(2);
            assertThatThrownBy(() -> service.sweep(SWORD)).isInstanceOf(BusinessException.class).hasMessageContaining("次数已用完");
            mail.claim(firstMail.id());
            var extra = service.unlockExtra(SWORD);
            assertThat(extra.dailyLimit()).isEqualTo(3);
            assertThat(extra.dailyExtra()).isOne();
            assertThat(extra.passOwned()).isZero();
            assertThatThrownBy(() -> service.unlockExtra(SWORD)).isInstanceOf(BusinessException.class).hasMessageContaining("没有试炼令");
            assertThat(mail.list(1).mails()).hasSize(1);
            assertThat(service.logs()).hasSize(2).allSatisfy(log -> assertThat(log.rewards().exp()).isPositive());
            assertThat(jdbc.queryForObject("SELECT stamina FROM players WHERE id=?", Integer.class, playerId)).isEqualTo(15);
            assertThat(jdbc.queryForMap("SELECT daily_attempts,daily_extra,total_clears FROM solo_dungeon_progress WHERE player_id=?", playerId))
                    .isEqualTo(Map.of("daily_attempts", 2, "daily_extra", 1, "total_clears", 2));
            assertThat(jdbc.queryForList("SELECT source_type FROM economy_logs WHERE player_id=? AND source_type LIKE 'SOLO_%' ORDER BY id",
                    String.class, playerId)).containsExactly("SOLO_DUNGEON", "SOLO_DUNGEON", "SOLO_DUNGEON_PASS");
        }
    }

    @Test void defeatDoesNotChangeRealVitalsOrConsumeADollOrAttempt() {
        setCombatStats(1, 0);
        jdbc.update("INSERT INTO player_items(player_id,item_code,category) VALUES(?,'item_substitute_doll','TOKEN')", playerId);
        try (var ignored = login()) {
            long before = playerVersion();
            var defeat = service.challenge(SWORD);
            assertThat(defeat.victory()).isFalse();
            assertThat(playerVersion()).as("only stamina changes on defeat").isEqualTo(before + 1);
            assertThat(defeat.progress().dailyAttempts()).isZero();
            assertThat(defeat.waves()).hasSize(1);
            assertThat(service.logs()).hasSize(1).allSatisfy(log -> assertThat(log.victory()).isFalse());
            assertThat(jdbc.queryForMap("SELECT hp,mp,stamina FROM players WHERE id=?", playerId))
                    .isEqualTo(Map.of("hp", 1, "mp", 80, "stamina", 20));
            assertThat(jdbc.queryForObject("SELECT quantity FROM player_items WHERE player_id=? AND item_code='item_substitute_doll'",
                    Integer.class, playerId)).isOne();
            assertThat(mail.list(1).mails()).isEmpty();
        }
    }

    private long playerVersion() {
        return jdbc.queryForObject("SELECT version FROM players WHERE id=?", Long.class, playerId);
    }

    private void setCombatStats(int hp, int atk) {
        jdbc.update("""
                UPDATE players SET realm_code='ZHUJI_1',realm_order=5,hp=?,max_hp=250,atk=?,spd=300,
                    stamina=25,max_stamina=100,stamina_updated_at='2026-12-21T08:00:00Z' WHERE id=?
                """, hp, atk, playerId);
    }

    private void allowNextAttempt() {
        jdbc.update("UPDATE solo_dungeon_logs SET created_at=created_at-interval '4 seconds' WHERE player_id=?", playerId);
    }
}
