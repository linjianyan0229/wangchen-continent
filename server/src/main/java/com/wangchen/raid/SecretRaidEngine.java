package com.wangchen.raid;

import static com.wangchen.raid.SecretRaidSession.*;
import static com.wangchen.team.TeamRoster.check;

import com.fasterxml.jackson.databind.JsonNode;
import com.wangchen.battle.BattleRoll;
import com.wangchen.battle.DamageSkillEffects;
import com.wangchen.common.BusinessException;
import com.wangchen.item.ElixirRecovery;

import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Single authoritative turn resolver. No I/O; the caller persists this state and costs together.
 */
@Component
public class SecretRaidEngine {
    static final int WINDOW = 25_000;
    private final BattleRoll roll;

    public SecretRaidEngine(BattleRoll roll) {
        this.roll = roll;
    }

    public void begin(SecretRaidSession s, JsonNode config, long now) {
        s.boss.config = config;
        double scale = config.path("sizeHpScale").path(String.valueOf(s.members.size())).asDouble();
        s.boss.hp = s.boss.maxHp = (int) Math.round(config.at("/baseStats/maxHp").asInt() * scale);
        s.roundDeadlineAt = now + WINDOW;
        s.log(config.path("name").asText() + "破封而出！秘境护阵已开启。");
    }

    static Slot slot(Fighter p, Action a) {
        boolean skill = "SKILL".equals(a.actionType());
        return (skill ? p.skills : p.items)
                .stream()
                        .filter(v -> v.code().equals(skill ? a.skillCode() : a.itemCode()))
                        .findFirst()
                        .orElseThrow(() -> new BusinessException(40000, "未装备此神通或未携带此丹药"));
    }

    public void submit(SecretRaidSession s, long id, Action a, long now) {
        Fighter p = s.member(id);
        check(p.alive() && !s.commands.containsKey(id), "重伤或已下达指令");
        check(now < s.roundDeadlineAt && "ACTIVE".equals(s.status), "指令窗口已关闭");
        switch (a.actionType()) {
            case "SKILL", "ITEM" -> {
                Slot v = slot(p, a);
                check(s.round >= v.availableRound, "尚在冷却");
                boolean item = "ITEM".equals(a.actionType());
                if (item)
                    check(
                            v.quantity > 0 && v.used < v.config.path("combatUseLimit").asInt(),
                            "本场丹药已用尽");
                else check(p.mp >= v.config.path("mpCost").asInt(), "灵力不足");
                JsonNode effect = v.config.path(item ? "useEffect" : "effect");
                if ("DUAL_RECOVERY".equals(effect.path("type").asText()))
                    check(p.hp < p.maxHp || p.mp < p.maxMp, "气血与灵力已满，无需服用丹药");
                boolean revive = "RAID_REVIVE".equals(effect.path("type").asText());
                if (revive || "skill_talisman_heal".equals(v.code())) {
                    var target = target(s, p, a, revive);
                    if (revive && s.members.stream().anyMatch(f -> !f.alive() && !f.revived))
                        check(!target.alive() && !target.revived, "请优先救治重伤队友");
                    else check(target.alive(), "无法治疗此目标");
                } else check(a.targetPlayerId() == null, "此指令不需要指定队友");
            }
            case "ATTACK", "DEFEND" -> check(a.targetPlayerId() == null, "此指令不需要指定队友");
            default -> throw new BusinessException(40000, "无效远征指令");
        }
        s.commands.put(id, a);
        s.revision++;
        if (s.members.stream()
                .filter(Fighter::alive)
                .allMatch(f -> s.commands.containsKey(f.playerId))) resolve(s, now);
    }

    public void timeout(SecretRaidSession s, long now) {
        if (!"ACTIVE".equals(s.status) || now < s.roundDeadlineAt) return;
        for (var p : s.members)
            if (p.alive() && !s.commands.containsKey(p.playerId)) {
                s.commands.put(p.playerId, new Action("ATTACK", null, null, null));
                s.log(p.daoName + "超时，自动普攻");
            }
        s.revision++;
        resolve(s, now);
    }

    private Fighter target(SecretRaidSession s, Fighter p, Action a, boolean revive) {
        if (a.targetPlayerId() != null) return s.member(a.targetPlayerId());
        return s.members.stream()
                .filter(f -> f.alive() || (revive && !f.revived))
                .min(Comparator.comparingDouble(f -> (double) f.hp / f.maxHp))
                .orElse(p);
    }

    static Buff buff(
            Fighter owner, Fighter ally, String name, int until, double shield, double reduction) {
        Buff b = new Buff();
        b.name = name;
        b.until = until;
        b.source = owner.playerId;
        b.shield = (int) Math.round(shield * ally.maxHp);
        b.reduction = reduction;
        ally.buffs.removeIf(old -> old.source == b.source && old.name.equals(name));
        ally.buffs.add(b);
        return b;
    }

    private void heal(
            SecretRaidSession s,
            Fighter owner,
            Fighter ally,
            double ratio,
            int flat,
            boolean revive) {
        if (!ally.alive()) {
            if (!revive || ally.revived) return;
            ally.revived = true;
            s.effects.add("vfx_revive_pillar");
            s.log(ally.daoName + "重新站起！");
        }
        int gain =
                Math.min(ally.maxHp - ally.hp, flat + (int) Math.ceil(ally.maxHp * ratio - 1e-9));
        owner.healing += gain;
        ally.hp += gain;
        s.log(ally.daoName + "气血 +" + gain);
    }

    private static double speed(Fighter p) {
        return p.spd * (1 + p.buffs.stream().mapToDouble(b -> b.speed).sum());
    }

    private void resolve(SecretRaidSession s, long now) {
        s.effects.clear();
        // Freeze initiative before anyone can be revived in this round.
        var actors =
                s.members.stream()
                        .filter(Fighter::alive)
                        .sorted(Comparator.comparingDouble(SecretRaidEngine::speed).reversed())
                        .toList();
        for (var p : actors) perform(s, p, s.commands.get(p.playerId));
        s.commands.clear();
        if (s.boss.hp <= 0) {
            finish(s, true);
            return;
        }
        var boss = s.boss;
        var phases = boss.config.path("phases");
        while (boss.phase < phases.size()
                && boss.hp <= boss.maxHp * phases.get(boss.phase).path("hpRatio").asDouble()) {
            var phase = phases.get(boss.phase++);
            boss.attackBonus = phase.path("attackBonus").asDouble();
            s.log(phase.path("text").asText());
        }
        var skills = boss.config.path("skills");
        // The warning occupies one whole command window, and survives a phase transition.
        if (s.telegraph != null) {
            bossTurn(s, skills.get(2));
            s.telegraph = null;
        } else if (s.round % (boss.phase == 2 ? 3 : 4) == (boss.phase == 2 ? 2 : 3)) {
            s.telegraph =
                    boss.config.path("name").asText()
                            + "正在蓄积【"
                            + skills.get(2).path("name").asText()
                            + "】，请开启护盾或防御！";
            s.log(s.telegraph);
        } else bossTurn(s, skills.get((s.round - 1) % 2));
        for (var p : s.members) p.buffs.removeIf(b -> b.until <= s.round);
        if (s.members.stream().noneMatch(Fighter::alive)) {
            finish(s, false);
            return;
        }
        s.round++;
        s.roundDeadlineAt = now + WINDOW;
    }

    private void perform(SecretRaidSession s, Fighter p, Action a) {
        if ("DEFEND".equals(a.actionType())) {
            p.mp = Math.min(p.maxMp, p.mp + (int) Math.ceil(p.maxMp * .1));
            buff(p, p, "防御", s.round, 0, .4);
            s.log(p.daoName + "凝神防御，恢复灵力");
            return;
        }
        if ("ATTACK".equals(a.actionType())) {
            s.effects.add("ATTACK");
            attack(s, p, 1, null);
            return;
        }
        var v = slot(p, a);
        var cfg = v.config;
        boolean item = "ITEM".equals(a.actionType());
        if (item) v.quantity--;
        else p.mp -= cfg.path("mpCost").asInt();
        v.used++;
        v.availableRound = s.round + 1 + cfg.path(item ? "combatCooldown" : "cooldown").asInt();
        var e = cfg.path(item ? "useEffect" : "effect");
        String name = cfg.path("name").asText();
        s.log(p.daoName + "使用【" + name + "】");
        double wood = "WOOD".equals(p.spiritRoot) ? 1.1 : 1,
                ice = "ICE".equals(p.spiritRoot) ? 1.12 : 1;
        int until = s.round + e.path("durationRounds").asInt(1) - 1;
        boolean team = "TEAM".equals(cfg.path("targetScope").asText());
        if (team) s.effects.add("vfx_" + v.code().substring(6) + "_team");
        else if (!"RAID_REVIVE".equals(e.path("type").asText())) s.effects.add(v.code());
        switch (e.path("type").asText()) {
            case "DAMAGE" -> {
                int rankPercent = 100 + 8 * (Math.clamp(v.level, 1, 4) - 1);
                attack(s, p, cfg.path("damageMultiplier").asDouble() * rankPercent / 100, e);
                applyDamageSkillEffects(s, p, e, name, until, rankPercent);
            }
            case "HEAL" -> {
                if (team) {
                    for (var ally : s.members)
                        if (ally.alive())
                            heal(s, p, ally, e.path("teamHealRatio").asDouble() * wood, 0, false);
                    s.members.stream()
                            .filter(f -> !f.alive() && !f.revived)
                            .findFirst()
                            .ifPresent(
                                    f ->
                                            heal(
                                                    s,
                                                    p,
                                                    f,
                                                    e.path("reviveRatio").asDouble() * wood,
                                                    0,
                                                    true));
                } else
                    heal(
                            s,
                            p,
                            item ? p : target(s, p, a, false),
                            e.path("maxHpRatio").asDouble() * wood,
                            e.path("flatAmount").asInt(),
                            false);
            }
            case "DUAL_RECOVERY" -> {
                var gain = ElixirRecovery.dual(e, p.hp, p.maxHp, p.mp, p.maxMp, p.spiritRoot);
                if (gain.hp() > 0) heal(s, p, p, 0, gain.hp(), false);
                p.mp += gain.mp();
                if (gain.mp() > 0) s.log(p.daoName + "恢复灵力 +" + gain.mp());
            }
            case "RAID_IMMORTAL_TEA" -> {
                heal(s, p, p, 0, (int) (p.maxHp * e.path("maxHpRatio").asDouble()), false);
                p.mp += Math.min(p.maxMp - p.mp, (int) (p.maxMp * e.path("maxMpRatio").asDouble()));
                buff(p, p, name, until, 0, e.path("damageReduction").asDouble()).attack = e.path("attackBonus").asDouble();
            }
            case "RAID_REVIVE" -> {
                var ally = target(s, p, a, true);
                if (ally.alive()) s.effects.add("vfx_elixir_great_heal");
                heal(
                        s,
                        p,
                        ally,
                        e.path(ally.alive() ? "maxHpRatio" : "reviveRatio").asDouble(),
                        0,
                        true);
            }
            case "RESTORE_MP" ->
                    p.mp =
                            Math.min(
                                    p.maxMp,
                                    p.mp
                                            + e.path("flatAmount").asInt()
                                            + (int)
                                                    Math.round(
                                                            p.maxMp
                                                                    * e.path("maxMpRatio")
                                                                            .asDouble()));
            case "SHIELD_AND_DAMAGE_REDUCTION", "SHIELD_BUFF", "DEFENSE_BUFF" -> {
                for (var f : team ? s.members : List.of(p))
                    if (f.alive())
                        buff(
                                                p,
                                                f,
                                                name,
                                                until,
                                                e.path(
                                                                        team
                                                                                ? "teamShieldRatio"
                                                                                : "shieldMaxHpRatio")
                                                                .asDouble()
                                                        * ice,
                                                e.path(team ? "teamReduction" : "damageReduction")
                                                        .asDouble())
                                        .attack =
                                e.path("attackBonus").asDouble();
            }
            case "ATTACK_BUFF", "SPD_BUFF", "BERSERK_BUFF" -> {
                var b = buff(p, p, name, until, 0, 0);
                b.attack = e.path("attackBonus").asDouble(e.path("value").asDouble());
                b.speed = e.path("spdBonusRatio").asDouble();
                b.crit = e.path("critBonus").asDouble(e.path("bonusCritChance").asDouble());
            }
            default -> throw new IllegalStateException("未知战斗效果");
        }
    }

    private void applyDamageSkillEffects(
            SecretRaidSession s, Fighter owner, JsonNode effect, String name, int until, int rankPercent) {
        if (DamageSkillEffects.grantsBuff(effect)) {
            double shieldRatio = effect.path("shieldMaxHpRatio").asDouble() * rankPercent
                    * DamageSkillEffects.shieldPercent(effect, owner.spiritRoot) / 10_000;
            Buff buff = buff(owner, owner, name, until, shieldRatio, effect.path("damageReduction").asDouble());
            buff.speed = effect.path("spdBonusRatio").asDouble();
            buff.crit = effect.path("bonusCritChance").asDouble();
        }
        if (effect.has("healMaxHpRatio")) {
            Fighter recipient = owner;
            if ("LOWEST_HP_ALLY".equals(effect.path("healTarget").asText())) {
                recipient = s.members.stream()
                        .filter(f -> f != owner && f.alive() && f.hp < f.maxHp)
                        .min(Comparator.comparingDouble(f -> (double) f.hp / f.maxHp))
                        .orElse(owner);
            }
            int gain = DamageSkillEffects.recovery(effect, owner.spiritRoot,
                    "healMaxHpRatio", recipient.maxHp, rankPercent);
            heal(s, owner, recipient, 0, gain, false);
        }
        if (effect.has("restoreMpRatio")) {
            int gain = DamageSkillEffects.recovery(effect, owner.spiritRoot, "restoreMpRatio", owner.maxMp, rankPercent);
            owner.mp += Math.min(owner.maxMp - owner.mp, gain);
        }
    }

    private void attack(SecretRaidSession s, Fighter p, double multiplier, JsonNode e) {
        var boss = s.boss;
        double power = 1 + p.buffs.stream().mapToDouble(b -> b.attack - b.weakness).sum();
        double crit =
                .05
                        + p.buffs.stream().mapToDouble(b -> b.crit).sum()
                        + Math.clamp(
                                (speed(p) - boss.config.at("/baseStats/spd").asInt()) * .005,
                                0,
                                .15);
        double critMultiplier = 1.5;
        if (e != null) {
            if (p.spiritRoot.equals(e.path("element").asText())) {
                if ("THUNDER".equals(p.spiritRoot)) multiplier *= 1.10;
                multiplier *= e.path("rootDamageMultiplier").asDouble(1);
                critMultiplier = e.path("rootCritMultiplier").asDouble(1.5);
            }
            crit += DamageSkillEffects.instantCrit(e);
            if (e.has("attackReduction")) {
                boss.weakUntil = s.round + e.path("durationRounds").asInt() - 1;
                boss.weakness = e.path("attackReduction").asDouble();
            }
        }
        double defense = DamageSkillEffects.effectiveDefense(boss.config.at("/baseStats/def").asDouble(), e);
        double raw = (p.atk * power * multiplier - defense * .5) * (1 + p.raidDamageBonus);
        int amount =
                (int)
                        Math.min(
                                boss.hp,
                                Math.max(
                                        1,
                                        Math.round(
                                                raw
                                                        * (roll.random() < crit
                                                                ? critMultiplier
                                                                : 1))));
        boss.hp -= amount;
        p.damage += amount;
        s.log(p.daoName + "造成 " + amount + " 点伤害");
    }

    private void bossTurn(SecretRaidSession s, JsonNode skill) {
        var boss = s.boss;
        var alive = s.members.stream().filter(Fighter::alive).toList();
        List<Fighter> targets =
                switch (skill.path("targetType").asText()) {
                    case "ALL" -> alive;
                    case "HIGHEST_ATK" ->
                            List.of(
                                    alive.stream()
                                            .max(Comparator.comparingInt(f -> f.atk))
                                            .orElseThrow());
                    default -> {
                        var choices = new ArrayList<>(alive);
                        int count = "TWO_RANDOM".equals(skill.path("targetType").asText()) ? 2 : 1;
                        while (choices.size() > count)
                            choices.remove((int) roll.between(0, choices.size() - 1));
                        yield choices;
                    }
                };
        if (skill.path("telegraph").asBoolean()) s.effects.add(skill.path("vfxCode").asText());
        double power =
                boss.config.at("/baseStats/atk").asDouble()
                        * skill.path("damageMultiplier").asDouble()
                        * (1 + boss.attackBonus)
                        * (boss.weakUntil >= s.round ? 1 - boss.weakness : 1);
        for (var f : targets) {
            double reduction = f.buffs.stream().mapToDouble(b -> b.reduction).max().orElse(0);
            double ward = "secret_thunder_palace".equals(s.regionCode) ? f.thunderReduction : 0;
            int damage =
                    (int)
                            Math.max(
                                    1,
                                    Math.round(
                                            (power - f.def * .5) * (1 - reduction) * (1 - ward)));
            for (var b : f.buffs) {
                int used = Math.min(damage, b.shield);
                b.shield -= used;
                damage -= used;
                if (used > 0 && b.source != f.playerId) s.member(b.source).absorbed += used;
            }
            f.hp = Math.max(0, f.hp - damage);
            s.log(
                    skill.path("name").asText()
                            + "击中"
                            + f.daoName
                            + " −"
                            + damage
                            + (f.alive() ? "" : " · 重伤倒地"));
            if (skill.hasNonNull("debuff")) {
                var debuff = skill.path("debuff");
                buff(f, f, "蚀力", s.round + debuff.path("durationRounds").asInt(), 0, 0).weakness =
                        debuff.path("attackReduction").asDouble();
            }
        }
    }

    private long range(JsonNode values) {
        return roll.between(values.get(0).asLong(), values.get(1).asLong());
    }

    private void finish(SecretRaidSession s, boolean won) {
        s.status = won ? "VICTORY" : "DEFEAT";
        s.telegraph = null;
        var rewards = s.boss.config.path("rewards");
        for (var f :
                s.members.stream()
                        .sorted(Comparator.comparingDouble(Fighter::contribution).reversed())
                        .toList()) {
            boolean mvp = won && s.scores.isEmpty();
            s.scores.add(
                    new Score(
                            f.playerId,
                            f.daoName,
                            f.realmName,
                            f.damage,
                            f.healing,
                            f.absorbed,
                            f.contribution(),
                            mvp));
            if (!f.alive()) f.hp = Math.max(1, (f.maxHp + 9) / 10);
            if (!won) continue;
            var drops = new ArrayList<Drop>();
            for (var d : rewards.path("drops"))
                if (roll.random() < d.path("chance").asDouble())
                    drops.add(
                            new Drop(
                                    d.path("itemCode").asText(),
                                    (int) range(d.path("quantityRange"))));
            int factor = mvp ? 120 : 100;
            s.rewards.put(
                    f.playerId,
                    new Reward(
                            range(rewards.path("expRange")) * factor / 100,
                            range(rewards.path("spiritStonesRange")) * factor / 100,
                            drops));
        }
        s.log(won ? "破阵成功！破阵魁首 · " + s.scores.getFirst().daoName() : "秘境护阵生效，全员保留一成气血退场。");
    }
}
