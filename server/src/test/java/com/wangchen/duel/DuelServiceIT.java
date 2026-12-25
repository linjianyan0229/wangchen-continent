package com.wangchen.duel;

import cn.dev33.satoken.stp.StpUtil;
import com.wangchen.ProgressionITSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import static org.assertj.core.api.Assertions.*;

class DuelServiceIT extends ProgressionITSupport {
    @Autowired DuelService service;

    @Test void bothSidesReplayWithoutMutationsAndOnlyInitiatorIsLimited() {
        long otherUser = jdbc.queryForObject("INSERT INTO users(username,password_hash) VALUES ('target','fixture') RETURNING id",Long.class);
        long other = jdbc.queryForObject("""
                INSERT INTO players(user_id,dao_name,spirit_root,realm_code,realm_order,hp,max_hp,mp,max_mp,atk,def,spd,idle_region_code)
                VALUES (?,'镜影','WOOD','LIANQI_1',1,5000,5000,80,80,5,500,40,'wild_bluestone') RETURNING id
                """,Long.class,otherUser);
        jdbc.update("UPDATE players SET hp=5000,max_hp=5000,atk=5,def=500 WHERE id=?",playerId);
        for (long id : new long[]{playerId,other}) jdbc.update("""
                INSERT INTO player_skills(player_id,skill_code,combat_slot) VALUES (?,'skill_sword_qi',1),(?,'skill_thunder',2)
                """,id,id);
        var before = jdbc.queryForList("SELECT * FROM players ORDER BY id");
        try (var auth=login()) {
            assertThatThrownBy(()->service.challenge(playerId)).hasMessageContaining("自己");
            var first=service.challenge(other);
            assertThat(first.rounds()).isEqualTo(25);
            assertThat(first.battleLog().getFirst().events().at("/0/actor").asText()).isEqualTo("enemy");
            for(int i=0;i<2;i++) {
                assertThat(first.battleLog().getFirst().events().get(i).path("actionCode").asText()).isEqualTo("skill_sword_qi");
                assertThat(first.battleLog().get(1).events().get(i).path("actionCode").asText()).isEqualTo("skill_thunder");
            }
            for(int i=1;i<20;i++) service.challenge(other);
            assertThatThrownBy(()->service.challenge(other)).hasMessageContaining("上限");
            auth.when(StpUtil::getLoginIdAsLong).thenReturn(otherUser);
            assertThat(service.logs()).hasSize(20);
            assertThat(service.logs().getLast().battleLog()).isEqualTo(first.battleLog());
            service.challenge(playerId);
            assertThat(service.logs().getFirst().defenderId()).isEqualTo(playerId);
            assertThat(jdbc.queryForList("SELECT * FROM players ORDER BY id")).isEqualTo(before);
            assertThat(jdbc.queryForList("SELECT * FROM economy_logs")).isEmpty();
        }
    }
}
