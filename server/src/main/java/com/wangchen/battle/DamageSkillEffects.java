package com.wangchen.battle;

import com.fasterxml.jackson.databind.JsonNode;

/** Shared rules for the attack and the caster's follow-up effects in both battle modes. */
public final class DamageSkillEffects {
    private DamageSkillEffects() {}

    public static double effectiveDefense(double defense, JsonNode effect) {
        double ignored = effect == null ? 0 : Math.clamp(effect.path("defIgnoreRatio").asDouble(), 0, 1);
        return defense * (1 - ignored);
    }

    public static double instantCrit(JsonNode effect) {
        return effect == null || effect.has("durationRounds") ? 0 : effect.path("bonusCritChance").asDouble();
    }

    public static boolean grantsBuff(JsonNode effect) {
        return effect.has("spdBonusRatio") || effect.has("shieldMaxHpRatio") || effect.has("damageReduction")
                || (effect.has("bonusCritChance") && effect.has("durationRounds"));
    }

    public static int shieldPercent(JsonNode effect, String root) {
        if ("ICE".equals(root)) return 112;
        return rootBonus(effect, root, "shieldRoot", "rootShieldBonusRatio");
    }

    public static int recovery(JsonNode effect, String root, String field, int maximum, int rankPercent) {
        int affinity = rootBonus(effect, root, "recoveryRoot", "rootRecoveryBonusRatio");
        return (int) Math.floor(maximum * effect.path(field).asDouble() * rankPercent * affinity / 10_000);
    }

    private static int rootBonus(JsonNode effect, String root, String field, String bonus) {
        return effect.path(field).asText().equals(root)
                ? 100 + (int) Math.round(effect.path(bonus).asDouble() * 100) : 100;
    }
}
