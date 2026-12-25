package com.wangchen.forge;

import com.wangchen.ProgressionITSupport;
import com.wangchen.common.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ForgeServiceIT extends ProgressionITSupport {
    @Autowired ForgeService forge;

    @Test
    void infusesWornSwordToTwelveWithV10EnhanceLogsAndSingleAnnouncement() {
        long id = jdbc.queryForObject("""
                INSERT INTO player_items(player_id,item_code,category,status,equip_slot,extra_data)
                VALUES (?,'equip_dao_breaker_sword','EQUIP','EQUIPPED','WEAPON','{"enhanceLevel":9}') RETURNING id
                """, Long.class, playerId);
        jdbc.update("""
                INSERT INTO player_items(player_id,item_code,category,quantity) VALUES
                (?,'mat_chaos_crystal','MATERIAL',9),(?,'mat_phoenix_feather','MATERIAL',9),
                (?,'mat_immortal_jade','MATERIAL',6)
                """, playerId, playerId, playerId);
        try (var ignored = login()) {
            int[] rates = {20,16,12};
            int[] stones = {3410,4620,6160};
            for (int target = 10; target <= 12; target++) {
                var before = forge.info();
                assertThat(before.materials()).hasSize(9);
                var next = before.items().getFirst().next();
                assertThat(next.targetLevel()).isEqualTo(target);
                assertThat(next.successRate()).isEqualTo(rates[target - 10]);
                assertThat(next.cost().spiritStones()).isEqualTo(stones[target - 10]);
                assertThat(next.cost().materials()).hasSize(3).containsEntry("mat_chaos_crystal", target - 8)
                        .containsEntry("mat_phoenix_feather", target - 8).containsEntry("mat_immortal_jade", target - 9);
                jdbc.update("UPDATE player_items SET extra_data=extra_data || '{\"enhanceBlessing\":100}'::jsonb WHERE id=?", id);
                var result = forge.enhance(id);
                assertThat(result.enhanceLevel()).isEqualTo(target);
                assertThat(result.enhanceBlessing()).isZero();
                assertThat(result.stats()).isEqualTo(next.stats());
                assertThat(result.spiritStones()).isEqualTo(before.spiritStones() - next.cost().spiritStones());
            }
            var after = forge.info();
            assertThat(after.items().getFirst().next()).isNull();
            assertThat(after.materials().values()).containsOnly(0L);
            assertThat(jdbc.queryForList("SELECT after_level FROM item_forge_logs WHERE action_type='ENHANCE' ORDER BY id", Integer.class))
                    .containsExactly(10, 11, 12);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM chat_messages WHERE content LIKE '【仙兵证道】%'", Integer.class)).isOne();
            assertThat(jdbc.queryForObject("SELECT atk FROM players WHERE id=?", Integer.class, playerId)).isGreaterThanOrEqualTo(257);
            assertThatThrownBy(() -> forge.enhance(id)).isInstanceOf(BusinessException.class).hasMessageContaining("满级");
        }
    }
}
