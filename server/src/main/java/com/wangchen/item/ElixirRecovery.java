package com.wangchen.item;

import com.fasterxml.jackson.databind.JsonNode;
import com.wangchen.common.BusinessException;
import com.wangchen.player.PlayerEntity;
import java.math.BigDecimal;
import java.math.RoundingMode;

/** Shared by inventory and tribulation. Check the effect before charging a dose. */
public final class ElixirRecovery {
    private ElixirRecovery() {}

    public static void apply(PlayerEntity player, JsonNode effect) {
        switch (effect.path("type").asText()) {
            case "HEAL" -> {
                if (player.getHp() >= player.getMaxHp()) throw new BusinessException(409, "气血已满，无需服用丹药");
                player.setHp(recover(player.getHp(), player.getMaxHp(), effect, "maxHpRatio", "WOOD".equals(player.getSpiritRoot())));
            }
            case "RESTORE_MP" -> {
                if (player.getMp() >= player.getMaxMp()) throw new BusinessException(409, "灵力已满，无需服用丹药");
                player.setMp(recover(player.getMp(), player.getMaxMp(), effect, "maxMpRatio", false));
            }
            default -> throw new BusinessException(400, "请选择回血或回灵丹药");
        }
    }

    private static int recover(int current, int maximum, JsonNode effect, String ratioField, boolean wood) {
        JsonNode flat = effect.path("flatAmount");
        JsonNode ratio = effect.path(ratioField);
        if ((!flat.isMissingNode() && (!flat.isIntegralNumber() || !flat.canConvertToInt() || flat.intValue() < 0))
                || (!ratio.isMissingNode() && (!ratio.isNumber() || !Double.isFinite(ratio.doubleValue())
                    || ratio.doubleValue() < 0))) throw new IllegalStateException("丹药恢复配置无效");
        BigDecimal amount = BigDecimal.valueOf(flat.asInt(0)).add(BigDecimal.valueOf(maximum)
                .multiply(ratio.isMissingNode() ? BigDecimal.ZERO : ratio.decimalValue()))
                .multiply(wood ? new BigDecimal("1.10") : BigDecimal.ONE).setScale(0, RoundingMode.DOWN);
        if (amount.signum() <= 0) throw new IllegalStateException("丹药恢复量必须大于零");
        return amount.add(BigDecimal.valueOf(current)).min(BigDecimal.valueOf(maximum)).intValueExact();
    }
}
