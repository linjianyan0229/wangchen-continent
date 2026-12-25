package com.wangchen.battle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.item.EquipmentEffects;
import com.wangchen.player.PlayerEntity;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Runs PvE/PvP on isolated BattleEngine state and never persists combat vitals. */
@Component
public class BattleSnapshotSimulator {
    public record Replay(int rounds, Integer winnerSide, List<BattleRound> battleLog) {}
    public record BattleRound(int round, int playerHp, int enemyHp, JsonNode events) {}
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final GameDataRegistry data;
    private final BattleEngine engine;

    public BattleSnapshotSimulator(JdbcTemplate jdbc, ObjectMapper mapper, GameDataRegistry data, BattleRoll roll) {
        this.jdbc = jdbc; this.mapper = mapper; this.data = data; this.engine = new BattleEngine(roll);
    }

    public Replay againstMonster(PlayerEntity player, JsonNode monster, int maxRounds) {
        ObjectNode state = base(player, monster);
        return run(state, monster, maxRounds);
    }

    public Replay duel(PlayerEntity left, PlayerEntity right, int maxRounds) {
        ObjectNode state = base(left, null);
        fillUnit(state.putObject("enemy"), right);
        loadSkills(state, "enemySkills", right.getId());
        return run(state, null, maxRounds);
    }

    private Replay run(ObjectNode state, JsonNode monster, int maxRounds) {
        List<BattleRound> replay = new ArrayList<>();
        int rounds = 0;
        while ("ACTIVE".equals(state.path("status").asText()) && rounds < maxRounds) {
            ObjectNode skill = BattleEngine.readySkill(state.path("player"), state.withArray("skills"));
            ObjectNode action = mapper.createObjectNode().put("actionType", "ATTACK");
            if (skill != null) action.put("actionType", "CAST_SKILL").put("skillCode", skill.path("code").asText());
            engine.advance(state, action, monster, .75);
            rounds++;
            replay.add(new BattleRound(rounds, state.at("/player/hp").asInt(), state.at("/enemy/hp").asInt(),
                    state.path("lastTurnEvents")));
        }
        Integer winner = switch (state.path("status").asText()) {
            case "VICTORY" -> 1;
            case "DEFEAT" -> 2;
            default -> null;
        };
        if (winner == null && monster == null) {
            long left = state.at("/player/hp").asLong() * state.at("/enemy/maxHp").asLong();
            long right = state.at("/enemy/hp").asLong() * state.at("/player/maxHp").asLong();
            if (left != right) winner = left > right ? 1 : 2;
        }
        return new Replay(rounds, winner, List.copyOf(replay));
    }

    private ObjectNode base(PlayerEntity player, JsonNode monster) {
        ObjectNode state = mapper.createObjectNode().put("battleId", "snapshot").put("revision", 0)
                .put("status", "ACTIVE").put("round", 1);
        fillUnit(state.putObject("player"), player);
        if (monster != null) {
            JsonNode stats = monster.path("baseStats");
            ObjectNode enemy = state.putObject("enemy").put("unitId", "enemy")
                    .put("name", monster.path("name").asText("塔中守卫"))
                    .put("title", monster.path("title").asText("锁妖塔守卫"))
                    .put("portrait", monster.path("portrait").asText("actors/monster_celestial_puppet.png"))
                    .put("hp", stats.path("maxHp").asInt()).put("maxHp", stats.path("maxHp").asInt())
                    .put("mp", 0).put("maxMp", 0).put("atk", stats.path("atk").asInt())
                    .put("def", stats.path("def").asInt()).put("spd", stats.path("spd").asInt()).put("spiritRoot", "").put("shield", 0);
            enemy.putArray("buffs");
        }
        loadSkills(state, "skills", player.getId());
        return state;
    }

    private void loadSkills(ObjectNode state, String key, long id) {
        var skills = state.putArray(key);
        jdbc.query("""
                SELECT skill_code, combat_slot, level, proficiency FROM player_skills
                WHERE player_id=? AND combat_slot BETWEEN 1 AND 4 ORDER BY combat_slot
                """, (rs, row) -> {
            ObjectNode skill = data.require("skills", rs.getString("skill_code")).deepCopy();
            int level = Math.max(rs.getInt("level"), BattleRoomManager.combatLevel(rs.getInt("proficiency")));
            skills.add(skill.put("slot", rs.getInt("combat_slot")).put("level", level).put("remainingCooldown", 0));
            return null;
        }, id);
    }

    private void fillUnit(ObjectNode unit, PlayerEntity player) {
        unit.put("unitId", "p" + player.getId()).put("name", player.getDaoName()).put("title", player.getSectTitle())
                .put("portrait", "actors/" + player.getAvatarCode() + ".png")
                .put("hp", player.getHp()).put("maxHp", player.getMaxHp()).put("mp", player.getMp())
                .put("maxMp", player.getMaxMp()).put("atk", player.getAtk()).put("def", player.getDef())
                .put("spd", player.getSpd()).put("spiritRoot", player.getSpiritRoot()).put("shield", 0);
        unit.putArray("buffs");
        EquipmentEffects effects = EquipmentEffects.worn(jdbc, player.getId(), data.readView());
        unit.put("thunderReduction", effects.thunderReduction());
        for (var shield : effects.shields()) {
            int amount = (int) Math.round(player.getMaxHp() * shield.personal());
            if (amount <= 0) continue;
            unit.withArray("buffs").addObject().put("code", shield.code()).put("name", shield.name())
                    .put("remainingRounds", 1).put("damageReduction", 0).put("attackBonus", 0)
                    .put("attackReduction", 0).put("shield", amount);
            unit.put("shield", unit.path("shield").asInt() + amount);
        }
    }
}
