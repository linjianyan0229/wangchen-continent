package com.wangchen.battle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wangchen.common.BusinessException;
import com.wangchen.item.ElixirRecovery;
import java.util.Iterator;

/** Pure candidate-state transitions. Inventory and rewards are committed by the room manager. */
public final class BattleEngine {
    private final BattleRoll roll;
    public BattleEngine(BattleRoll roll) { this.roll = roll; }

    public void validate(ObjectNode state, JsonNode action) {
        String type = action.path("actionType").asText();
        if (!java.util.Set.of("ATTACK", "CAST_SKILL", "USE_ITEM", "FLEE").contains(type))
            throw new BusinessException(400, "未知战斗指令");
        ObjectNode player = unit(state, "player");
        if ("CAST_SKILL".equals(type)) {
            JsonNode skill = skill(state, action.path("skillCode").asText());
            if (skill.path("remainingCooldown").asInt() > 0) throw new BusinessException(409, "神通尚在冷却");
            if (player.path("mp").asInt() < skill.path("mpCost").asInt()) throw new BusinessException(409, "灵力不足");
            if ("HEAL".equals(skill.path("effect").path("type").asText())
                    && player.path("hp").asInt() >= player.path("maxHp").asInt())
                throw new BusinessException(409, "气血已满");
        }
        if ("USE_ITEM".equals(type)) {
            if (!action.path("itemId").isIntegralNumber() || !action.path("itemId").canConvertToLong()
                    || action.path("itemId").asLong() <= 0) throw new BusinessException(400, "请选择丹药");
            JsonNode item = item(state, action.path("itemId").asLong());
            if (item.path("quantity").asInt() <= 0) throw new BusinessException(409, "丹药已用尽");
            if (item.path("remainingCooldown").asInt() > 0) throw new BusinessException(409, "丹药尚在冷却");
            if (item.path("used").asInt() >= item.path("combatUseLimit").asInt())
                throw new BusinessException(409, "该丹药已达单场使用上限");
            String effect = item.path("useEffect").path("type").asText();
            if ("DUAL_RECOVERY".equals(effect) && player.path("hp").asInt() >= player.path("maxHp").asInt()
                    && player.path("mp").asInt() >= player.path("maxMp").asInt())
                throw new BusinessException(409, "气血与灵力已满，无需服用丹药");
            if (("HEAL".equals(effect) && player.path("hp").asInt() >= player.path("maxHp").asInt())
                    || ("RESTORE_MP".equals(effect) && player.path("mp").asInt() >= player.path("maxMp").asInt()))
                throw new BusinessException(409, "气血或灵力已满，无需服药");
        }
        String target = action.path("targetUnitId").asText();
        if (!target.isBlank()) {
            boolean self = "USE_ITEM".equals(type) || ("CAST_SKILL".equals(type)
                    && "SELF".equals(skill(state, action.path("skillCode").asText()).path("targetType").asText()));
            if (!unit(state, self ? "player" : "enemy").path("unitId").asText().equals(target))
                throw new BusinessException(400, "无效的战斗目标");
        }
    }

    public void advance(ObjectNode state, JsonNode action, JsonNode monster, double baseFleeChance) {
        state.putArray("lastTurnEvents");
        ObjectNode player = unit(state, "player"), enemy = unit(state, "enemy");
        int round = state.path("round").asInt();
        // A cooldown of N blocks the next N actions, including CD 1.
        tickCooldowns(state.withArray("skills")); tickCooldowns(state.withArray("items"));
        if ("USE_ITEM".equals(action.path("actionType").asText())) {
            // Inventory was consumed successfully; apply the potion immediately before the response attack.
            playerTurn(state, action); enemyTurn(state, monster);
            finishRound(state, player, enemy, round); return;
        }
        int playerSpd = effectiveSpd(player), enemySpd = effectiveSpd(enemy);
        if ("FLEE".equals(action.path("actionType").asText())
                && roll.random() < BattleRoll.fleeChance(baseFleeChance, playerSpd, enemySpd)) {
            event(state, player, player, "FLEE", "FLEE", "逃跑").put("fleeSuccess", true);
            state.put("status", "FLED"); log(state, "你掠出战圈，成功脱身。"); return;
        }
        boolean first = playerSpd >= enemySpd;
        if (!first) enemyTurn(state, monster);
        if (alive(player) && alive(enemy)) playerTurn(state, action);
        if (first && alive(player) && alive(enemy)) enemyTurn(state, monster);
        finishRound(state, player, enemy, round);
    }

    private static void finishRound(ObjectNode state, ObjectNode player, ObjectNode enemy, int round) {
        tickBuffs(player, round); tickBuffs(enemy, round);
        if (!alive(enemy)) { state.put("status", "VICTORY"); log(state, "妖兽伏诛，此战告捷。"); }
        else if (!alive(player)) { state.put("status", "DEFEAT"); log(state, "你气血耗尽，此战落败。"); }
        else state.put("round", Math.incrementExact(round));
    }

    private void playerTurn(ObjectNode state, JsonNode action) {
        ObjectNode player = unit(state, "player"), enemy = unit(state, "enemy");
        switch (action.path("actionType").asText()) {
            case "ATTACK" -> hit(state, player, enemy, 1, "ATTACK", "ATTACK", "普攻");
            case "FLEE" -> {
                event(state, player, player, "FLEE", "FLEE", "逃跑");
                log(state, "脱身未成，妖兽封住了退路！");
            }
            case "CAST_SKILL" -> {
                ObjectNode skill = (ObjectNode) skill(state, action.path("skillCode").asText());
                cast(state, player, enemy, skill);
            }
            case "USE_ITEM" -> {
                ObjectNode item = (ObjectNode) item(state, action.path("itemId").asLong());
                item.put("quantity", item.path("quantity").asInt() - 1);
                int used = Math.incrementExact(item.path("used").asInt());
                for (JsonNode row : state.withArray("items")) if (item.path("itemCode").equals(row.path("itemCode"))) {
                    ((ObjectNode) row).put("used", used).put("remainingCooldown", item.path("combatCooldown").asInt());
                }
                apply(state, player, item.path("useEffect"), 100, "USE_ITEM", item.path("itemCode").asText(), item.path("name").asText());
            }
            default -> throw new IllegalStateException("Unvalidated battle action");
        }
    }

    static ObjectNode readySkill(JsonNode actor, ArrayNode skills) {
        for (JsonNode skill : skills) {
            if (skill.path("remainingCooldown").asInt() > 0 || actor.path("mp").asInt() < skill.path("mpCost").asInt()) continue;
            if ("HEAL".equals(skill.at("/effect/type").asText()) && actor.path("hp").asLong() * 3 >= actor.path("maxHp").asLong() * 2) continue;
            return (ObjectNode) skill;
        }
        return null;
    }

    private void cast(ObjectNode state, ObjectNode player, ObjectNode enemy, ObjectNode skill) {
        player.put("mp", player.path("mp").asInt() - skill.path("mpCost").asInt());
        skill.put("remainingCooldown", skill.path("cooldown").asInt());
        skill.put("casts", Math.incrementExact(skill.path("casts").asInt()));
        JsonNode effect = skill.path("effect");
        int rankPercent = 100 + 8 * (Math.clamp(skill.path("level").asInt(1), 1, 4) - 1);
        String code = skill.path("code").asText(), name = skill.path("name").asText();
        if ("DAMAGE".equals(effect.path("type").asText())) {
            double multiplier = skill.path("damageMultiplier").asDouble() * rankPercent / 100;
            if ("THUNDER".equals(player.path("spiritRoot").asText()) && "THUNDER".equals(effect.path("element").asText()))
                multiplier *= 1.10;
            if (effect.path("element").asText().equals(player.path("spiritRoot").asText()))
                multiplier *= effect.path("rootDamageMultiplier").asDouble(1.0);
            ObjectNode result = hit(state, player, enemy, multiplier, "CAST_SKILL", code, name, effect);
            applyDamageSkillEffects(state, player, effect, rankPercent, result);
        } else apply(state, player, effect, rankPercent, "CAST_SKILL", code, name);
    }

    private void enemyTurn(ObjectNode state, JsonNode monster) {
        ObjectNode enemy = unit(state, "enemy");
        if (state.has("enemySkills")) {
            ObjectNode selected = readySkill(enemy, state.withArray("enemySkills"));
            tickCooldowns(state.withArray("enemySkills"));
            if (selected == null) hit(state, enemy, unit(state, "player"), 1, "ATTACK", "ATTACK", "普攻");
            else cast(state, enemy, unit(state, "player"), selected);
            return;
        }
        JsonNode skills = monster.path("skills");
        // Special move every third round, otherwise a normal attack.
        JsonNode special = skills.isEmpty() ? null : skills.get(Math.max(0, state.path("round").asInt() / 3 - 1) % skills.size());
        if (state.path("round").asInt() % 3 != 0 || special == null) {
            hit(state, enemy, unit(state, "player"), 1, "ATTACK", "ENEMY_ATTACK", "扑击"); return;
        }
        if ("DAMAGE".equals(special.path("type").asText()))
            hit(state, enemy, unit(state, "player"), special.path("damageMultiplier").asDouble(1), "CAST_SKILL",
                    special.path("code").asText(), special.path("name").asText());
        else apply(state, enemy, special, 100, "CAST_SKILL", special.path("code").asText(), special.path("name").asText());
    }

    private void apply(ObjectNode state, ObjectNode target, JsonNode effect, int rankPercent, String kind, String code, String name) {
        ObjectNode event = event(state, target, target, kind, code, name);
        String type = effect.path("type").asText();
        switch (type) {
            case "HEAL", "HEAL_AND_SHIELD" -> {
                int previous = target.path("hp").asInt();
                int healing = "WOOD".equals(target.path("spiritRoot").asText()) ? 110 : 100;
                int amount = recovery(effect, target.path("maxHp").asInt(),
                        "HEAL_AND_SHIELD".equals(type) ? "healMaxHpRatio" : "maxHpRatio", rankPercent, healing);
                target.put("hp", (int) Math.min(target.path("maxHp").asLong(), (long) previous + amount));
                event.put("healHp", target.path("hp").asInt() - previous);
                log(state, target.path("name").asText() + "施展/服用【" + name + "】，恢复气血 +" + (target.path("hp").asInt() - previous));
                if ("HEAL_AND_SHIELD".equals(type)) {
                    buff(state, target, effect, rankPercent, code, name); event.put("buffCode", code);
                }
            }
            case "DUAL_RECOVERY" -> {
                int hp = target.path("hp").asInt(), mp = target.path("mp").asInt();
                var gain = ElixirRecovery.dual(effect, hp, target.path("maxHp").asInt(), mp,
                        target.path("maxMp").asInt(), target.path("spiritRoot").asText());
                target.put("hp", hp + gain.hp()).put("mp", mp + gain.mp());
                event.put("healHp", gain.hp()).put("restoreMp", gain.mp());
                log(state, "服用【" + name + "】，恢复气血 +" + gain.hp() + "，灵力 +" + gain.mp());
            }
            case "RAID_IMMORTAL_TEA" -> {
                for (String stat : java.util.List.of("hp", "mp")) {
                    String key = stat.equals("hp") ? "maxHp" : "maxMp";
                    int max = target.path(key).asInt(), current = target.path(stat).asInt();
                    int gain = Math.min(max - current, recovery(effect, max, key + "Ratio", 100, 100));
                    target.put(stat, current + gain);
                    event.put(stat.equals("hp") ? "healHp" : "restoreMp", gain);
                }
                buff(state, target, effect, rankPercent, code, name);
                event.put("buffCode", code);
                log(state, "服用【" + name + "】，恢复气血与灵力，攻势与护体增强。");
            }
            case "RESTORE_MP" -> {
                int previous = target.path("mp").asInt();
                target.put("mp", (int) Math.min(target.path("maxMp").asLong(), (long) previous
                        + recovery(effect, target.path("maxMp").asInt(), "maxMpRatio", 100, 100)));
                event.put("restoreMp", target.path("mp").asInt() - previous);
                log(state, "服用【" + name + "】，恢复灵力 +" + (target.path("mp").asInt() - previous));
            }
            case "ATTACK_BUFF", "DEFENSE_BUFF", "SPD_BUFF", "BERSERK_BUFF", "SHIELD_AND_DAMAGE_REDUCTION", "SHIELD_BUFF" -> {
                event.put("buffCode", code);
                buff(state, target, effect, rankPercent, code, name);
                event.put("shieldAfter", target.path("shield").asInt());
                log(state, target.path("name").asText() + "获得【" + name + "】加持。");
            }
            default -> throw new IllegalStateException("未支持的战斗效果 " + type);
        }
    }

    private static void buff(ObjectNode state, ObjectNode target, JsonNode effect, int rankPercent, String code, String name) {
        ArrayNode buffs = target.withArray("buffs");
        for (int i = buffs.size() - 1; i >= 0; i--) if (code.equals(buffs.get(i).path("code").asText())) buffs.remove(i);
        ObjectNode buff = buffs.addObject();
        buff.put("code", code).put("name", name).put("remainingRounds", effect.path("durationRounds").asInt(2))
                .put("appliedRound", state.path("round").asInt());
        buff.put("damageReduction", effect.path("damageReduction").asDouble());
        buff.put("attackBonus", effect.has("attackBonus") ? effect.path("attackBonus").asDouble()
                : "ATTACK_BUFF".equals(effect.path("type").asText()) ? effect.path("value").asDouble() : 0);
        buff.put("spdBonusRatio", effect.path("spdBonusRatio").asDouble());
        buff.put("critBonus", effect.path("critBonus").asDouble(effect.path("bonusCritChance").asDouble()));
        buff.put("attackReduction", effect.path("attackReduction").asDouble());
        int shielding = DamageSkillEffects.shieldPercent(effect, target.path("spiritRoot").asText());
        buff.put("shield", scaled(target.path("maxHp").asDouble() * effect.path("shieldMaxHpRatio").asDouble(),
                rankPercent, shielding));
        refreshShield(target);
    }

    private static void applyDamageSkillEffects(ObjectNode state, ObjectNode player, JsonNode effect,
                                                int rankPercent, ObjectNode result) {
        boolean grantsBuff = DamageSkillEffects.grantsBuff(effect);
        if (!grantsBuff && !effect.has("healMaxHpRatio") && !effect.has("restoreMpRatio")) return;

        // Preserve a single replay event. A dodge avoids the hit, not the caster's own effects.
        result.put("effectTarget", player == unit(state, "player") ? "player" : "enemy");
        String code = result.path("actionCode").asText(), name = result.path("actionName").asText();
        if (grantsBuff) {
            buff(state, player, effect, rankPercent, code, name);
            result.put("buffCode", code).put("shieldAfter", player.path("shield").asInt());
            log(state, player.path("name").asText() + "获得【" + name + "】加持。");
        }
        String root = player.path("spiritRoot").asText();
        int hp = Math.min(player.path("maxHp").asInt() - player.path("hp").asInt(),
                DamageSkillEffects.recovery(effect, root, "healMaxHpRatio", player.path("maxHp").asInt(), rankPercent));
        int mp = Math.min(player.path("maxMp").asInt() - player.path("mp").asInt(),
                DamageSkillEffects.recovery(effect, root, "restoreMpRatio", player.path("maxMp").asInt(), rankPercent));
        if (hp > 0 || mp > 0) {
            player.put("hp", player.path("hp").asInt() + hp).put("mp", player.path("mp").asInt() + mp);
            result.put("healHp", hp).put("restoreMp", mp);
            log(state, "【" + name + "】" + (hp > 0 ? "恢复气血 +" + hp : "") + (mp > 0 ? " 恢复灵力 +" + mp : ""));
        }
    }

    private void hit(ObjectNode state, ObjectNode actor, ObjectNode target, double multiplier, String kind, String code, String name) {
        hit(state, actor, target, multiplier, kind, code, name, null);
    }

    private ObjectNode hit(ObjectNode state, ObjectNode actor, ObjectNode target, double multiplier, String kind, String code,
                     String name, JsonNode effect) {
        ObjectNode event = event(state, actor, target, kind, code, name);
        int attackerSpd = effectiveSpd(actor), defenderSpd = effectiveSpd(target);
        if (roll.random() < BattleRoll.dodgeChance(attackerSpd, defenderSpd)) {
            event.put("dodged", true);
            log(state, target.path("name").asText() + "闪避了【" + name + "】。");
            return event;
        }
        double bonusCrit = DamageSkillEffects.instantCrit(effect);
        for (JsonNode buff : actor.withArray("buffs")) bonusCrit += buff.path("critBonus").asDouble();
        boolean crit = roll.random() < Math.clamp(BattleRoll.critChance(attackerSpd, defenderSpd) + bonusCrit, 0, .45);
        double critMultiplier = "FIRE".equals(actor.path("spiritRoot").asText()) ? 1.6 : 1.5;
        if (effect != null && effect.path("element").asText().equals(actor.path("spiritRoot").asText()))
            critMultiplier = effect.path("rootCritMultiplier").asDouble(critMultiplier);
        double attack = 1, attackReduction = 0, reduction = 0;
        for (JsonNode buff : actor.withArray("buffs")) attack += buff.path("attackBonus").asDouble();
        for (JsonNode buff : actor.withArray("buffs")) attackReduction += buff.path("attackReduction").asDouble();
        attack *= 1 - Math.clamp(attackReduction, 0, .9);
        for (JsonNode buff : target.withArray("buffs")) reduction = Math.max(reduction, buff.path("damageReduction").asDouble());
        if ("leopard_thunder_pounce".equals(code)) reduction = 1 - (1 - reduction) * (1 - target.path("thunderReduction").asDouble());
        double defense = DamageSkillEffects.effectiveDefense(target.path("def").asDouble(), effect);
        long value = Math.max(1, Math.round((actor.path("atk").asDouble() * multiplier * attack
                - defense * .5) * (.92 + roll.random() * .16) * (1 - reduction) * (crit ? critMultiplier : 1)));
        int damage = (int) Math.min(Integer.MAX_VALUE, value), absorbed = 0;
        for (JsonNode row : target.withArray("buffs")) {
            ObjectNode buff = (ObjectNode) row;
            int used = Math.min(damage, buff.path("shield").asInt());
            buff.put("shield", buff.path("shield").asInt() - used); damage -= used; absorbed += used;
        }
        target.put("hp", Math.max(0, target.path("hp").asInt() - damage));
        refreshShield(target);
        // Damage matches the existing log (after shields, including overkill). Expiry is not a shield break.
        event.put("crit", crit).put("damage", damage).put("shieldAbsorbed", absorbed)
                .put("shieldBroken", absorbed > 0 && target.path("shield").asInt() == 0).put("killed", !alive(target));
        if (effect != null && effect.path("attackReduction").asDouble() > 0) {
            ObjectNode weakened = effect.deepCopy();
            weakened.put("type", "DEBUFF");
            buff(state, target, weakened, 100, code + "_weakness", name + "·攻势受制");
            event.put("buffCode", code + "_weakness");
        }
        log(state, actor.path("name").asText() + "使出【" + name + "】，" + (crit ? "会心一击！" : "") + target.path("name").asText()
                + "气血 -" + damage + (absorbed > 0 ? "（护盾吸收 " + absorbed + "）" : ""));
        return event;
    }

    /** One event per executed action, in execution order; sides are independent of unit IDs and names. */
    private static ObjectNode event(ObjectNode state, ObjectNode actor, ObjectNode target, String kind, String code, String name) {
        ArrayNode events = state.withArray("lastTurnEvents");
        int seq = events.size() + 1;
        return events.addObject().put("seq", seq)
                .put("actor", actor == unit(state, "player") ? "player" : "enemy")
                .put("target", target == unit(state, "player") ? "player" : "enemy")
                .put("kind", kind).put("actionCode", code).put("actionName", name)
                .put("dodged", false).put("crit", false)
                .put("damage", 0).put("shieldAbsorbed", 0).put("shieldBroken", false)
                .put("healHp", 0).put("restoreMp", 0).putNull("buffCode")
                .put("fleeSuccess", false).put("killed", false);
    }

    private static void tickCooldowns(ArrayNode rows) {
        for (JsonNode row : rows) ((ObjectNode) row).put("remainingCooldown", Math.max(0, row.path("remainingCooldown").asInt() - 1));
    }
    private static void tickBuffs(ObjectNode unit, int round) {
        Iterator<JsonNode> rows = unit.withArray("buffs").iterator();
        while (rows.hasNext()) {
            ObjectNode buff = (ObjectNode) rows.next();
            int left = buff.path("remainingRounds").asInt() - 1;
            if (left <= 0) rows.remove(); else buff.put("remainingRounds", left);
        }
        refreshShield(unit);
    }
    private static void refreshShield(ObjectNode unit) {
        long sum = 0; for (JsonNode b : unit.withArray("buffs")) sum += b.path("shield").asInt();
        unit.put("shield", Math.min(Integer.MAX_VALUE, sum));
    }
    static int effectiveSpd(JsonNode unit) {
        double ratio = 0;
        for (JsonNode buff : unit.path("buffs")) ratio += buff.path("spdBonusRatio").asDouble();
        return (int) Math.clamp(Math.round(unit.path("spd").asLong() * (1 + ratio)), 0, Integer.MAX_VALUE);
    }
    private static int recovery(JsonNode effect, int maximum, String field, int rankPercent, int rootPercent) {
        return scaled(effect.path("flatAmount").asDouble() + maximum * effect.path(field).asDouble(), rankPercent, rootPercent);
    }
    private static int scaled(double amount, int rankPercent, int rootPercent) {
        return (int) Math.floor(amount * rankPercent * rootPercent / 10_000);
    }
    static ObjectNode unit(ObjectNode state, String name) { return (ObjectNode) state.path(name); }
    static JsonNode skill(ObjectNode state, String code) {
        for (JsonNode s : state.withArray("skills")) if (code.equals(s.path("code").asText())) return s;
        throw new BusinessException(400, "该神通未装配");
    }
    static JsonNode item(ObjectNode state, long id) {
        for (JsonNode i : state.withArray("items")) if (id == i.path("itemId").asLong()) return i;
        throw new BusinessException(404, "丹药不存在或不属于当前角色");
    }
    static boolean alive(JsonNode unit) { return unit.path("hp").asInt() > 0; }
    static void log(ObjectNode state, String text) {
        ArrayNode logs = state.withArray("recentLogs");
        logs.addObject().put("round", state.path("round").asInt()).put("text", text);
        while (logs.size() > 50) logs.remove(0);
    }
}
