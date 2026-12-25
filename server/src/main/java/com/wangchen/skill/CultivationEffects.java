package com.wangchen.skill;

import com.fasterxml.jackson.databind.JsonNode;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.sect.SectSupport;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Shared source for settlement and player snapshot cultivation rates. */
@Component
public class CultivationEffects {
    private final JdbcTemplate jdbc;
    private final GameDataRegistry gameData;

    public CultivationEffects(JdbcTemplate jdbc, GameDataRegistry gameData) {
        this.jdbc = jdbc;
        this.gameData = gameData;
    }

    public BigDecimal idleExpMultiplier(long playerId) {
        int vein = SectSupport.vein(jdbc, playerId);
        BigDecimal multiplier = mainMultiplier(playerId);
        if (vein == 0) return multiplier;
        return multiplier.multiply(BigDecimal.valueOf(100L + SectSupport.level(vein).expPercent(), 2));
    }

    public record Main(String code, int level) {}

    /** Read legacy proficiency even before the first post-upgrade victory persists its rank. */
    public static java.util.Optional<Main> main(JdbcTemplate jdbc, long playerId) {
        List<Main> rows = jdbc.query("""
                SELECT skill_code, level, proficiency FROM player_skills
                WHERE player_id = ? AND is_main_cultivation = TRUE
                """, (rs, row) -> new Main(rs.getString("skill_code"),
                        Math.max(rs.getInt("level"), CultivationLevel.level(rs.getInt("proficiency")))), playerId);
        return rows.stream().findFirst();
    }

    private BigDecimal mainMultiplier(long playerId) {
        var main = main(jdbc, playerId);
        if (main.isEmpty()) return BigDecimal.ONE;
        JsonNode skill = gameData.require("skills", main.get().code());
        if (!"CULTIVATION".equals(skill.path("type").asText())) {
            throw new IllegalStateException("Main cultivation must be a CULTIVATION skill");
        }
        JsonNode bonus = skill.path("passiveBonus").path("idleExpMultiplier");
        if (bonus.isMissingNode()) return BigDecimal.ONE;
        if (!bonus.isNumber() || !Double.isFinite(bonus.doubleValue())
                || bonus.decimalValue().signum() < 0) {
            throw new IllegalStateException("Invalid cultivation idle experience bonus");
        }
        return BigDecimal.ONE.add(CultivationLevel.scaleBonus(bonus.decimalValue(), main.get().level()));
    }
}
