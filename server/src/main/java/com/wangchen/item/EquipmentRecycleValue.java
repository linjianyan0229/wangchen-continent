package com.wangchen.item;

import com.fasterxml.jackson.databind.JsonNode;
import com.wangchen.common.BusinessException;
import java.math.BigInteger;

final class EquipmentRecycleValue {
    private EquipmentRecycleValue() { }

    static long calculate(JsonNode config, JsonNode extra) {
        if (!"EQUIP".equals(config.path("category").asText()) || extra == null || !extra.isObject()) {
            throw new BusinessException(409, "装备回收数据无效");
        }
        JsonNode override = config.path("recycleStones");
        long base;
        if (!override.isMissingNode()) {
            if (!override.isIntegralNumber() || !override.canConvertToLong() || override.longValue() <= 0) {
                throw new BusinessException(409, "装备回收价格无效");
            }
            base = override.longValue();
        } else {
            base = switch (config.path("rarity").asText()) {
                case "COMMON" -> 15;
                case "UNCOMMON" -> 45;
                case "RARE" -> 120;
                case "EPIC" -> 320;
                case "LEGENDARY" -> 800;
                default -> throw new BusinessException(409, "装备品阶无效");
            };
        }
        JsonNode affixes = extra.path("affixes");
        if (!affixes.isMissingNode() && !affixes.isArray()) {
            throw new BusinessException(409, "装备词条数据无效");
        }
        // Round each item's complete price down once; never use floating point or reroll affixes.
        try {
            long affixPrice = BigInteger.valueOf(base).multiply(BigInteger.valueOf(10L + affixes.size()))
                    .divide(BigInteger.TEN).longValueExact();
            int level = extra.path("enhanceLevel").asInt(0);
            if (level < 0 || level > EquipmentEffects.MAX_ENHANCEMENT) throw new BusinessException(409, "装备淬炼等级无效");
            return Math.addExact(affixPrice, Math.multiplyExact((long) level, 30L));
        } catch (ArithmeticException error) {
            throw new BusinessException(409, "装备回收灵石超出上限");
        }
    }

    static int reforgeStones(JsonNode config) {
        return switch (config.path("rarity").asText()) {
            case "EPIC" -> 1;
            case "LEGENDARY" -> 2;
            default -> 0;
        };
    }
}
