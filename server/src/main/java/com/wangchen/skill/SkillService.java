package com.wangchen.skill;

import com.fasterxml.jackson.databind.JsonNode;
import com.wangchen.common.BusinessException;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.idle.IdleService;
import com.wangchen.player.PlayerAccess;
import com.wangchen.player.PlayerEntity;
import com.wangchen.player.PlayerStatCalculator;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SkillService {
    private final PlayerAccess access;
    private final JdbcTemplate jdbc;
    private final GameDataRegistry gameData;
    private final IdleService idleService;
    private final PlayerStatCalculator stats;

    public SkillService(PlayerAccess access, JdbcTemplate jdbc, GameDataRegistry gameData,
                        IdleService idleService, PlayerStatCalculator stats) {
        this.access = access;
        this.jdbc = jdbc;
        this.gameData = gameData;
        this.idleService = idleService;
        this.stats = stats;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> switchMain(String suppliedSkillCode) {
        PlayerEntity player = access.lockCurrent();
        access.requireNoBattle(player);
        String code = normalizeCode(suppliedSkillCode);
        JsonNode skill = requireLearned(player, code, "CULTIVATION");
        // Joins this transaction and still sees the old main cultivation.
        idleService.settle();
        jdbc.update("""
                UPDATE player_skills SET is_main_cultivation = FALSE
                WHERE player_id = ? AND is_main_cultivation = TRUE
                """, player.getId());
        requireUpdated(jdbc.update("""
                UPDATE player_skills SET is_main_cultivation = TRUE, combat_slot = NULL
                WHERE player_id = ? AND skill_code = ?
                """, player.getId(), code));
        stats.recalculate(player, false);
        return Map.of("message", "已主修「" + skill.path("name").asText() + "」");
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> equipSlot(String suppliedSkillCode, Integer slot) {
        PlayerEntity player = access.lockCurrent();
        access.requireNoBattle(player);
        String code = normalizeCode(suppliedSkillCode);
        if (slot != null && (slot < 1 || slot > 4)) {
            throw new BusinessException(400, "神通槽位须为 1 至 4，或 null 卸下");
        }
        JsonNode skill = requireLearned(player, code, "COMBAT");
        // Clear both old locations before assigning, including occupied targets.
        // A displaced skill is unequipped; it never shares a unique slot.
        jdbc.update("""
                UPDATE player_skills SET combat_slot = NULL
                WHERE player_id = ? AND (skill_code = ? OR combat_slot = ?)
                """, player.getId(), code, slot);
        requireUpdated(jdbc.update("""
                UPDATE player_skills SET combat_slot = ?
                WHERE player_id = ? AND skill_code = ?
                """, slot, player.getId(), code));
        return Map.of("message", slot == null ? "已卸下「" + skill.path("name").asText() + "」"
                : "已将「" + skill.path("name").asText() + "」装配至神通槽 " + slot);
    }

    private JsonNode requireLearned(PlayerEntity player, String code, String type) {
        JsonNode skill = gameData.require("skills", code);
        if (!type.equals(skill.path("type").asText())) {
            throw new BusinessException(400, "CULTIVATION".equals(type) ? "请选择修炼功法" : "请选择战斗神通");
        }
        List<Long> owned = jdbc.query("""
                SELECT id FROM player_skills WHERE player_id = ? AND skill_code = ? FOR UPDATE
                """, (rs, row) -> rs.getLong("id"), player.getId(), code);
        if (owned.isEmpty()) throw new BusinessException(403, "尚未学会此功法或神通，请先使用对应书籍");
        if (player.getRealmOrder() < skill.path("unlockRealmOrder").asInt(1)) {
            throw new BusinessException(403, "境界不足，尚不能使用此功法或神通");
        }
        return skill;
    }

    private static void requireUpdated(int updated) {
        if (updated != 1) throw new BusinessException(409, "技能状态发生变化，请重试");
    }

    private static String normalizeCode(String code) {
        if (code == null || code.isBlank() || code.length() > 64) {
            throw new BusinessException(400, "请选择有效的功法或神通");
        }
        return code.strip();
    }
}
