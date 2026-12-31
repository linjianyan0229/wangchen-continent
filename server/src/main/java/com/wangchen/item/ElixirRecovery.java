package com.wangchen.item;

import com.fasterxml.jackson.databind.JsonNode;
import com.wangchen.common.BusinessException;
import com.wangchen.player.PlayerEntity;
import java.math.BigDecimal;
import java.math.RoundingMode;

/** Inventory, tribulation, combat and raids share the same recovery rounding and caps. */
public final class ElixirRecovery {
    private ElixirRecovery() {}

    public static void apply(PlayerEntity player, JsonNode effect) {
        switch (effect.path("type").asText()) {
            case "DUAL_RECOVERY" -> {
                if (player.getHp() >= player.getMaxHp() && player.getMp() >= player.getMaxMp())
                    throw new BusinessException(409, "气血与灵力已满，无需服用丹药");
                var gain = dual(effect, player.getHp(), player.getMaxHp(), player.getMp(), player.getMaxMp(),
                        player.getSpiritRoot());
                player.setHp(player.getHp() + gain.hp());
                player.setMp(player.getMp() + gain.mp());
            }
            case "HEAL" -> {
                if (player.getHp() >= player.getMaxHp()) throw new BusinessException(409, "气血已满，无需服用丹药");
                player.setHp(recover(player.getHp(), player.getMaxHp(), effect, "flatAmount", "maxHpRatio", "WOOD".equals(player.getSpiritRoot())));
            }
            case "RESTORE_MP" -> {
                if (player.getMp() >= player.getMaxMp()) throw new BusinessException(409, "灵力已满，无需服用丹药");
                player.setMp(recover(player.getMp(), player.getMaxMp(), effect, "flatAmount", "maxMpRatio", false));
            }
            default -> throw new BusinessException(400, "请选择回血或回灵丹药");
        }
    }

    public record Gain(int hp, int mp) {}

    public static Gain dual(JsonNode effect, int hp, int maxHp, int mp, int maxMp, String root) {
        return new Gain(recover(hp, maxHp, effect, "flatHp", "maxHpRatio", "WOOD".equals(root)) - hp,
                recover(mp, maxMp, effect, "flatMp", "maxMpRatio", false) - mp);
    }

    private static int recover(int current, int maximum, JsonNode effect, String flatField, String ratioField, boolean wood) {
        JsonNode flat = effect.path(flatField);
        JsonNode ratio = effect.path(ratioField);
        if ((!flat.isMissingNode() && (!flat.isIntegralNumber() || !flat.canConvertToInt() || flat.intValue() < 0))
                || (!ratio.isMissingNode() && (!ratio.isNumber() || !Double.isFinite(ratio.doubleValue())
                    || ratio.doubleValue() < 0))) throw new IllegalStateException("丹药恢复配置无效");
        BigDecimal amount = BigDecimal.valueOf(flat.asInt(0)).add(BigDecimal.valueOf(maximum)
                .multiply(ratio.isMissingNode() ? BigDecimal.ZERO : ratio.decimalValue()))
                .multiply(wood ? new BigDecimal("1.10") : BigDecimal.ONE).setScale(0, RoundingMode.DOWN);
        if (amount.signum() <= 0 && !"DUAL_RECOVERY".equals(effect.path("type").asText())) throw new IllegalStateException("丹药恢复量必须大于零");
        return amount.add(BigDecimal.valueOf(current)).min(BigDecimal.valueOf(maximum)).intValueExact();
    }
}
