package com.wangchen.sect;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.battle.BattleRoll;
import com.wangchen.common.BusinessException;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.mail.MailService;
import com.wangchen.player.PlayerEntity;
import com.wangchen.sect.SectBossBattle.Beast;
import com.wangchen.sect.SectWeeklyService.*;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.time.Instant;
import java.util.List;

class SectWeeklyServiceTest {
    @Test
    void shanghaiMondayRollsOverIsoYearAndRestartsQuota() {
        var before = Period.at(Instant.parse("2025-12-28T15:59:59Z"));
        assertThat(before.week()).isEqualTo("2025-W52");
        assertThat(before.resetsAt()).isEqualTo(Instant.parse("2025-12-28T16:00:00Z"));
        assertThat(Period.at(before.resetsAt()).week()).isEqualTo("2026-W01");
    }

    @Test
    void shopRequiresVeinBalanceAndWeeklyAllowance() {
        var good = new Goods("test", "测试", "mat_chaos_crystal", 1, 320, 5, 2);
        assertThatThrownBy(() -> good.check(4, 0, 320)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> good.check(5, 2, 320)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> good.check(5, 1, 319)).isInstanceOf(BusinessException.class);
        good.check(5, 1, 320);
    }

    @Test
    void wardAllowsFiveRoundsButOnlyActualDamageIsRanked() {
        var roll = mock(BattleRoll.class);
        when(roll.random()).thenReturn(.5);
        var battle = new SectBossBattle(new ObjectMapper(), roll);
        var p = new PlayerEntity();
        p.setAtk(100);
        p.setDef(1);
        p.setSpd(1);
        p.setHp(1);
        p.setMaxHp(20);
        p.setMp(20);
        p.setMaxMp(20);
        p.setSpiritRoot("FIRE");
        p.setDaoName("观澜");
        var log = battle.fight(p, Beast.tier(2), 130, List.of());
        assertThat(log)
                .extracting(SectBossBattle.BossRound::damage)
                .containsExactly(88, 42, 0, 0, 0);
        assertThat(p.getHp()).isOne();
        assertThat(Beast.tier(3).hp).isEqualTo(45000);
        assertThat(Beast.tier(2).hp).isEqualTo(12000);
        SectWeeklyService.canAttack(1, 1);
        assertThatThrownBy(() -> SectWeeklyService.canAttack(2, 1))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> SectWeeklyService.canAttack(0, 0))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void onlyStarBeastLeaderCanReceiveAegisWithRolledAffix() throws Exception {
        var json = new ObjectMapper();
        var data = new GameDataRegistry(json, new org.springframework.core.io.DefaultResourceLoader());
        data.initialize();
        var service = new SectWeeklyService(null, json, data, null, null, null, null, null, null);
        var rewards = service.rankRewards(Beast.STAR_BEAST, 1, .049);
        assertThat(rewards).extracting(r -> r.itemCode())
                .containsExactly("mat_immortal_jade", "mat_reforge_stone", "equip_immortal_aegis");
        assertThat(rewards.getLast().extraData().path("affixes")).hasSize(1);
        assertThat(service.rankRewards(Beast.STAR_BEAST, 1, .05)).hasSize(2);
        assertThat(service.rankRewards(Beast.STAR_BEAST, 2, 0)).hasSize(1);
        assertThat(service.rankRewards(Beast.WYRM, 1, 0)).hasSize(2);
    }

    @Test
    void onlyOnePayoutForAllParticipantsAndExtraMailForTopThree() throws Exception {
        var db = mock(JdbcTemplate.class);
        var support = mock(SectSupport.class);
        var mail = mock(MailService.class);
        var service =
                new SectWeeklyService(
                        db,
                        new ObjectMapper(),
                        mock(GameDataRegistry.class),
                        null,
                        null,
                        null,
                        support,
                        null,
                        mail);
        when(db.update(startsWith("UPDATE sect_weekly_bosses SET reward_distributed"), eq(1L)))
                .thenReturn(1, 0);
        when(db.query(
                        startsWith("SELECT p.id"),
                        org.mockito.ArgumentMatchers.<RowMapper<DamageRank>>any(),
                        eq(1L)))
                .thenReturn(
                        List.of(
                                new DamageRank(1, "甲", 4),
                                new DamageRank(2, "乙", 3),
                                new DamageRank(3, "丙", 2),
                                new DamageRank(4, "丁", 1)));
        var instance = new Instance(1, Beast.APE, 0);
        service.distribute(7, instance);
        service.distribute(7, instance);
        var attachments = ArgumentCaptor.forClass(MailService.Attachments.class);
        verify(mail, times(7))
                .send(
                        anyLong(),
                        eq(MailService.Type.SECT_NOTICE),
                        anyString(),
                        anyString(),
                        attachments.capture());
        assertThat(attachments.getAllValues())
                .extracting(MailService.Attachments::spiritStones)
                .containsExactly(600L, 0L, 600L, 0L, 600L, 0L, 600L);
        assertThat(attachments.getAllValues().get(1).items().getFirst().itemCode())
                .isEqualTo("mat_star_sand");
        verify(support).announce(eq(7L), contains("镇宗捷报"));
        verify(db).update(startsWith("UPDATE sects SET funds=funds+300"), eq(7L));
    }
}
