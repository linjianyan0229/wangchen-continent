package com.wangchen.sect;

import com.wangchen.ProgressionITSupport;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;

class SectWeeklyServiceIT extends ProgressionITSupport {
    @Autowired SectWeeklyService service;

    @ParameterizedTest
    @CsvSource({
            "1,vein_tiger,12000,55,24,35,120,200,mat_thunder_wood",
            "2,vein_tiger,12000,55,24,35,120,200,mat_thunder_wood",
            "3,nether_ape,45000,190,95,110,600,600,mat_star_sand",
            "4,crimson_wyrm,120000,380,165,260,1800,1200,mat_phoenix_feather",
            "5,chaos_star_beast,300000,680,280,520,4200,2400,mat_immortal_jade"
    })
    void weeklyInstanceAndPayout(int vein, String code, int hp, int atk, int def, int stones,
                                 int exp, int dividend, String material) {
        long sect = jdbc.queryForObject("INSERT INTO sects(name,leader_id,spirit_vein_level) VALUES ('器宗',?,?) RETURNING id",
                Long.class, playerId, vein);
        jdbc.update("INSERT INTO sect_members(sect_id,player_id,role) VALUES (?,?,'LEADER')", sect, playerId);
        try (var ignored = login()) {
            var boss = service.boss();
            assertThat(boss.bossCode()).isEqualTo("sect_boss_" + code);
            assertThat(new int[]{boss.maxHp(),boss.atk(),boss.def(),boss.spiritStones(),boss.exp()})
                    .containsExactly(hp,atk,def,stones,exp);
            jdbc.update("UPDATE sect_weekly_bosses SET current_hp=1 WHERE sect_id=?", sect);
            assertThat(service.attack().currentHp()).isZero();
            assertThat(jdbc.queryForObject("SELECT spirit_stones FROM players WHERE id=?", Long.class, playerId)).isEqualTo(100000 + stones);
            assertThat(jdbc.queryForObject("SELECT exp FROM players WHERE id=?", Long.class, playerId)).isEqualTo(exp);
            assertThat(jdbc.queryForObject("SELECT attachments->>'spiritStones' FROM mails WHERE title LIKE '破魔分红%'", String.class))
                    .isEqualTo(String.valueOf(dividend));
            assertThat(jdbc.queryForObject("SELECT attachments::text FROM mails WHERE title LIKE '镇宗战功%'", String.class))
                    .contains(material);
        }
    }
}
