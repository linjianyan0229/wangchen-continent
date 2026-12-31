package com.wangchen.sect;

import com.wangchen.ProgressionITSupport;
import com.wangchen.item.ItemService;
import com.wangchen.idle.IdleService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;

class SectSermonServiceIT extends ProgressionITSupport {
    private static final java.time.Instant NOW = java.time.Instant.parse("2026-12-21T08:00:00Z");
    @Autowired SectSermonService sermon;
    @Autowired ItemService items;
    @Autowired IdleService idle;

    @BeforeEach
    void isolateSettlementCalls() {
        clearInvocations(idle);
    }

    @Test void sermonOnceAndIncenseCap() {
        try (var ignored=login()) {
            assertThatThrownBy(sermon::sermon).hasMessageContaining("加入宗门");
            var sect=jdbc.queryForObject("INSERT INTO sects(name,leader_id,spirit_vein_level) VALUES('灵山',?,2) RETURNING id",Long.class,playerId);
            jdbc.update("INSERT INTO sect_members(sect_id,player_id,contribution) VALUES(?,?,400)",sect,playerId);
            assertThat(sermon.status().claimedToday()).isFalse();
            var result=sermon.sermon();
            assertThat(result.expGained()).isEqualTo(120);
            assertThat(result.contributionGained()).isEqualTo(30);
            assertThat(sermon.status().participantsToday()).isOne();
            assertThatThrownBy(sermon::sermon).hasMessageContaining("今日已");
            jdbc.update("UPDATE players SET realm_order=4 WHERE id=?",playerId);
            long item=jdbc.queryForObject("INSERT INTO player_items(player_id,item_code,category,quantity) VALUES(?,'item_incense_exp_boost','ELIXIR',7) RETURNING id",Long.class,playerId);
            for(int i=1;i<=6;i++) {
                items.use(item);
                assertThat(jdbc.queryForObject("SELECT extract(epoch from (exp_buff_until-exp_buff_started_at)) FROM players WHERE id=?",Long.class,playerId)).isEqualTo(7200L*i);
            }
            assertThatThrownBy(()->items.use(item)).hasMessageContaining("上限");
            assertThat(jdbc.queryForObject("SELECT quantity FROM player_items WHERE id=?",Integer.class,item)).isOne();
        }
    }

    @Test void mixedIncenseKeepsTheStrongerBonusAndAppliesEachDurationCap() {
        try (var ignored = login()) {
            jdbc.update("UPDATE players SET realm_order=14, idle_settled_at=? WHERE id=?",
                    java.sql.Timestamp.from(NOW.minusSeconds(60)), playerId);
            String insert = "INSERT INTO player_items(player_id,item_code,category,quantity) VALUES(?,?,'ELIXIR',7) RETURNING id";
            long low = jdbc.queryForObject(insert, Long.class, playerId, "item_incense_exp_boost");
            long high = jdbc.queryForObject(insert, Long.class, playerId, "elixir_saint_incense");
            items.use(low);
            var upgraded = items.use(high);
            verify(idle).settle();
            assertThat(upgraded.get("message").toString()).contains("太初悟道香", "80%");
            assertThat(items.use(low).get("message").toString()).contains("悟道灵香", "80%");
            assertThat(jdbc.queryForObject("SELECT exp_buff_ratio FROM players WHERE id=?", Double.class, playerId)).isEqualTo(.8);
            assertThat(jdbc.queryForObject("SELECT exp_buff_until FROM players WHERE id=?", java.sql.Timestamp.class, playerId)
                    .toInstant()).isEqualTo(NOW.plusSeconds(7 * 3600));
            for (int i = 0; i < 3; i++) items.use(high);
            assertThatThrownBy(() -> items.use(low)).hasMessageContaining("12 小时");
            assertThatThrownBy(() -> items.use(high)).hasMessageContaining("18 小时");
            assertThat(jdbc.queryForObject("SELECT quantity FROM player_items WHERE id=?", Integer.class, high)).isEqualTo(3);
        }
    }

    @Test void expiredIncenseIsSettledBeforeRelighting() {
        try (var ignored=login()) {
            jdbc.update("UPDATE players SET realm_order=4,exp_buff_ratio=0.50,exp_buff_started_at=?,exp_buff_until=?,idle_settled_at=? WHERE id=?",
                    java.sql.Timestamp.from(NOW.minusSeconds(14_400)), java.sql.Timestamp.from(NOW.minusSeconds(7_200)),
                    java.sql.Timestamp.from(NOW.minusSeconds(18_000)), playerId);
            long item=jdbc.queryForObject("INSERT INTO player_items(player_id,item_code,category,quantity) VALUES(?,'item_incense_exp_boost','ELIXIR',1) RETURNING id",Long.class,playerId);
            items.use(item);
            verify(idle).settle();
            assertThat(jdbc.queryForObject("SELECT exp_buff_started_at FROM players WHERE id=?",java.sql.Timestamp.class,playerId).toInstant()).isEqualTo(NOW);
        }
    }
}
