package com.wangchen.tower;

import com.wangchen.ProgressionITSupport;
import com.wangchen.common.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import static org.assertj.core.api.Assertions.*;

class TowerServiceIT extends ProgressionITSupport {
    @Autowired TowerService service;

    private void ready() {
        jdbc.update("UPDATE tower_challenge_logs SET created_at=created_at-interval '4 seconds' WHERE player_id=?", playerId);
    }

    @Test void allFloorsDailyCapMilestonesAndWeeklyReset() {
        try (var ignored = login()) {
            jdbc.update("UPDATE players SET hp=1000000,max_hp=1000000,atk=1000000,spd=500 WHERE id=?",playerId);
            for (int floor=1; floor<=100; floor++) {
                if (floor>1 && floor%15==1) {
                    assertThatThrownBy(service::challenge).hasMessageContaining("领满");
                    jdbc.update("UPDATE tower_progress SET attempt_date=attempt_date-1 WHERE player_id=?",playerId);
                }
                assertThat(service.status().nextGuardPreview().floor()).isEqualTo(floor);
                var result = service.challenge();
                assertThat(result.victory()).isTrue();
                assertThat(result.dailyAttempts()).isEqualTo((floor-1)%15+1);
                assertThat(result.bestFloor()).isEqualTo(floor);
                assertThat(result.battleLog()).hasSize(result.rounds());
                if (floor%5==0) {
                    var items = result.rewards().path("items");
                    assertThat(items.at("/1/itemCode").asText()).isEqualTo("mat_reforge_stone");
                    assertThat(items.at("/1/quantity").asInt()).isEqualTo(floor%10==0?2:1);
                    if (floor>=80 && floor%10==0) assertThat(items.at("/2/itemCode").asText()).isEqualTo("mat_chaos_crystal");
                }
                ready();
            }
            assertThat(service.logs()).hasSize(20);
            assertThat(service.status().nextGuardPreview()).isNull();
            assertThatThrownBy(service::challenge).isInstanceOf(BusinessException.class).hasMessageContaining("绝顶");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM mails WHERE receiver_id=?",Integer.class,playerId)).isEqualTo(10);
            jdbc.update("UPDATE tower_progress SET week_key='2026-W50' WHERE player_id=?",playerId);
            var reset = service.status();
            assertThat(reset.weeklyFloor()).isZero();
            assertThat(reset.bestFloor()).isEqualTo(100);
            assertThat(reset.dailyAttempts()).isZero();
            jdbc.update("UPDATE tower_progress SET weekly_floor=9 WHERE player_id=?", playerId);
            assertThat(service.challenge().floor()).isEqualTo(10);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM mails WHERE receiver_id=?",Integer.class,playerId)).isEqualTo(10);
        }
    }

    @Test void defeatNeverConsumesVitalsDollOrAttempts() {
        try (var ignored=login()) {
            jdbc.update("UPDATE players SET hp=1,atk=1 WHERE id=?",playerId);
            jdbc.update("INSERT INTO player_items(player_id,item_code,category) VALUES(?,'item_substitute_doll','TOKEN')",playerId);
            var before = jdbc.queryForMap("SELECT * FROM players WHERE id=?",playerId);
            assertThat(service.challenge().victory()).isFalse();
            assertThat(service.status().dailyAttempts()).isZero();
            assertThatThrownBy(service::challenge).hasMessageContaining("频繁");
            assertThat(jdbc.queryForMap("SELECT * FROM players WHERE id=?",playerId)).isEqualTo(before);
            assertThat(jdbc.queryForObject("SELECT quantity FROM player_items WHERE player_id=?",Integer.class,playerId)).isOne();
        }
    }
}
