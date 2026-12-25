package com.wangchen.sect;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wangchen.battle.BattleEngine;
import com.wangchen.battle.BattleRoll;
import com.wangchen.player.PlayerEntity;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Only the damage report leaves the simulation. Never settle a normal battle or persist combat
 * vitals.
 */
@Component
public class SectBossBattle {
    enum Beast {
        TIGER("sect_boss_vein_tiger", "噬脉玄虎", 12000, 55, 24, 35, 120, 200, "mat_thunder_wood"),
        APE("sect_boss_nether_ape", "九幽镇岳魔猿", 45000, 190, 95, 110, 600, 600, "mat_star_sand"),
        WYRM("sect_boss_crimson_wyrm", "赤炎煌蛟", 120000, 380, 165, 260, 1800, 1200, "mat_phoenix_feather"),
        STAR_BEAST("sect_boss_chaos_star_beast", "混沌星兽", 300000, 680, 280, 520, 4200, 2400, "mat_immortal_jade");
        final String code, title, prize;
        final int hp, atk, def, stones, exp, dividend;

        Beast(
                String code,
                String title,
                int hp,
                int atk,
                int def,
                int stones,
                int exp,
                int dividend,
                String prize) {
            this.code = code;
            this.title = title;
            this.hp = hp;
            this.atk = atk;
            this.def = def;
            this.stones = stones;
            this.exp = exp;
            this.dividend = dividend;
            this.prize = prize;
        }

        static Beast tier(int vein) {
            return vein <= 2 ? TIGER : vein == 3 ? APE : vein == 4 ? WYRM : STAR_BEAST;
        }

        static Beast from(String code) {
            for (var b : values()) if (b.code.equals(code)) return b;
            throw new IllegalStateException("未知镇宗妖兽");
        }
    }

    public record BossRound(int round, String action, boolean critical, int damage, int absorbed) {}

    private final ObjectMapper json;
    private final BattleEngine engine;

    public SectBossBattle(ObjectMapper json, BattleRoll roll) {
        this.json = json;
        engine = new BattleEngine(roll);
    }

    List<BossRound> fight(PlayerEntity p, Beast beast, int remaining, List<ObjectNode> skills) {
        var state = json.createObjectNode().put("round", 1);
        var actor =
                state.putObject("player")
                        .put("name", p.getDaoName())
                        .put("spiritRoot", p.getSpiritRoot())
                        .put("maxHp", p.getMaxHp())
                        .put("hp", p.getHp())
                        .put("maxMp", p.getMaxMp())
                        .put("mp", p.getMp())
                        .put("atk", p.getAtk())
                        .put("def", p.getDef())
                        .put("spd", p.getSpd());
        state.putObject("enemy")
                .put("name", beast.title)
                .put("hp", Integer.MAX_VALUE)
                .put("atk", beast.atk)
                .put("def", beast.def)
                .put("spd", 0);
        state.putArray("skills").addAll(skills);
        var log = new ArrayList<BossRound>();
        for (int round = 1; round <= 5; round++) {
            state.put("round", round).put("status", "ACTIVE");
            actor.put("hp", Math.max(1, actor.path("hp").asInt()));
            var action = json.createObjectNode().put("actionType", "ATTACK");
            for (var skill : skills) {
                if (skill.path("remainingCooldown").asInt() > 0
                        || actor.path("mp").asInt() < skill.path("mpCost").asInt()) continue;
                if (!"DAMAGE".equals(skill.at("/effect/type").asText())
                        && actor.path("hp").asInt() > p.getMaxHp() / 3) continue;
                action.put("actionType", "CAST_SKILL")
                        .put("skillCode", skill.path("code").asText());
                break;
            }
            engine.advance(state, action, json.createObjectNode(), 0);
            JsonNode hit = state.at("/lastTurnEvents/0"), response = state.at("/lastTurnEvents/1");
            int damage = Math.min(remaining, hit.path("damage").asInt());
            remaining -= damage;
            log.add(
                    new BossRound(
                            round,
                            hit.path("actionName").asText(),
                            hit.path("crit").asBoolean(),
                            damage,
                            response.path("damage").asInt()
                                    + response.path("shieldAbsorbed").asInt()));
        }
        return List.copyOf(log);
    }
}
