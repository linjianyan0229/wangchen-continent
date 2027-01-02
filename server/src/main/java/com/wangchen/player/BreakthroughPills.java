package com.wangchen.player;

import com.fasterxml.jackson.databind.JsonNode;
import com.wangchen.common.BusinessException;
import com.wangchen.gamedata.GameDataRegistry;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.stream.IntStream;
import org.springframework.jdbc.core.JdbcTemplate;

/** Shared authoritative pill policy for breakthroughs and lightning gates. */
public final class BreakthroughPills {
    public static final List<String> CODES = List.of(
            "elixir_breakthrough", "elixir_bt_zhuji", "elixir_bt_jindan",
            "elixir_yuanying", "elixir_huashen", "elixir_dujie", "elixir_bt_lianxu",
            "elixir_breakthrough_supreme", "elixir_dujie_ascend", "elixir_bt_dacheng",
            "elixir_bt_zhenxian", "elixir_feisheng_supreme", "elixir_bt_jinxian");
    private BreakthroughPills() {}
    public static String code(String requested) {
        String code = requested == null ? CODES.getFirst() : requested;
        if (!CODES.contains(code)) throw new BusinessException(400, "请选择有效的破境丹药");
        return code;
    }
    public static BigDecimal bonus(String code, int order) {
        return new BigDecimal(switch (code(code)) {
            case "elixir_breakthrough" -> order <= 6 ? "0.20" : order <= 9 ? "0.10" : "0";
            case "elixir_bt_zhuji" -> order <= 6 ? "0.22" : order <= 8 ? "0.10" : "0";
            case "elixir_bt_jindan" -> order <= 9 ? "0.24" : order <= 12 ? "0.12" : "0";
            case "elixir_yuanying" -> order <= 9 ? "0.22" : order <= 12 ? "0.10" : "0";
            case "elixir_huashen" -> order <= 12 ? "0.20" : order <= 15 ? "0.10" : "0";
            case "elixir_dujie" -> order <= 15 ? "0.25" : order <= 20 ? "0.10" : "0";
            case "elixir_bt_lianxu" -> order <= 16 ? "0.26" : order <= 20 ? "0.12" : "0";
            case "elixir_breakthrough_supreme" -> order <= 15 ? "0.30" : order <= 20 ? "0.18" : "0.08";
            case "elixir_dujie_ascend" -> order <= 20 ? "0.24" : "0.12";
            case "elixir_bt_dacheng" -> order <= 20 ? "0.26" : "0.14";
            case "elixir_bt_zhenxian" -> order <= 22 ? "0.28" : "0.18";
            case "elixir_feisheng_supreme" -> "0.28";
            case "elixir_bt_jinxian" -> "0.30";
            default -> throw new IllegalStateException("未配置破境丹加成");
        });
    }
    public static BigDecimal rate(JsonNode realm, String code, int count) {
        int order = realm.path("order").asInt();
        BigDecimal added = bonus(code, order).multiply(BigDecimal.valueOf(count));
        return realm.path("breakthroughRate").decimalValue()
                .add(added.min(realm.path("pillBonusCap").decimalValue()))
                .min(rateCap(realm));
    }
    public static BigDecimal rateCap(JsonNode realm) {
        int order = realm.path("order").asInt();
        return order <= 3 ? BigDecimal.ONE : order <= 14 ? new BigDecimal("0.90") : new BigDecimal("0.85");
    }
    public static BigDecimal shieldRatio(JsonNode item) {
        return item.path("useEffect").path("shieldMaxHpRatio").decimalValue();
    }

    public enum UnavailableReason {
        HIGHEST_REALM("已达当前版本最高境界"),
        REALM_TOO_LOW("境界不足，无法服用此破境丹"),
        INEFFECTIVE("此丹对当前境界已无效"),
        RATE_CAPPED("当前成功率已封顶，无需服用此丹"),
        OUT_OF_STOCK("破境丹不足");

        private final String message;
        UnavailableReason(String message) { this.message = message; }
    }

    private record DoseLimit(int effectivePills, UnavailableReason reason) {}

    private static DoseLimit limit(JsonNode realm, JsonNode item, String code, boolean hasNext) {
        if (!hasNext) return new DoseLimit(0, UnavailableReason.HIGHEST_REALM);
        int order = realm.path("order").asInt();
        if (order < item.path("requiredRealmOrder").asInt(1)) return new DoseLimit(0, UnavailableReason.REALM_TOO_LOW);
        BigDecimal bonus = bonus(code, order);
        if (bonus.signum() == 0) return new DoseLimit(0, UnavailableReason.INEFFECTIVE);
        BigDecimal headroom = rateCap(realm).subtract(realm.path("breakthroughRate").decimalValue());
        BigDecimal gain = headroom.min(realm.path("pillBonusCap").decimalValue());
        if (gain.signum() <= 0) return new DoseLimit(0, UnavailableReason.RATE_CAPPED);
        int effectivePills = gain.divide(bonus, 0, RoundingMode.CEILING).min(BigDecimal.valueOf(100)).intValueExact();
        return new DoseLimit(effectivePills, null);
    }

    public record Preview(String code, String name, long owned, BigDecimal bonus, int requiredRealmOrder,
                          boolean available, UnavailableReason unavailableReason, int effectivePills, int maxPills,
                          BigDecimal firstDoseBonus, BigDecimal effectiveBonusCap, BigDecimal shieldMaxHpRatio,
                          List<BigDecimal> rates) {}

    public static Preview preview(JsonNode realm, JsonNode item, String code, long owned, boolean hasNext) {
        DoseLimit limit = limit(realm, item, code, hasNext);
        int effective = limit.effectivePills();
        int max = (int) Math.min(effective, owned);
        List<BigDecimal> rates = IntStream.rangeClosed(0, effective).mapToObj(count -> rate(realm, code, count)).toList();
        BigDecimal base = rates.getFirst();
        return new Preview(code, item.path("name").asText(), owned, bonus(code, realm.path("order").asInt()),
                item.path("requiredRealmOrder").asInt(1), effective > 0,
                limit.reason() == null && owned == 0 ? UnavailableReason.OUT_OF_STOCK : limit.reason(),
                effective, max, effective > 0 ? rates.get(1).subtract(base) : BigDecimal.ZERO,
                rates.getLast().subtract(base), effective > 0 && realm.has("tribulation") ? shieldRatio(item) : BigDecimal.ZERO,
                rates);
    }
    public static long count(JdbcTemplate jdbc, long playerId, String code) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(quantity),0) FROM player_items WHERE player_id=? AND item_code=? AND category='ELIXIR' AND status='BAG'", Long.class, playerId, code);
    }
    /** Validate and lock the required inventory before either gate spends any resources. */
    public static PillUse prepare(JdbcTemplate jdbc, GameDataRegistry.ReadView view, PlayerEntity player, JsonNode realm,
                                  String code, int count, boolean hasNext) {
        code(code);
        if (count < 0 || count > 100) throw new BusinessException(400, "破境丹数量须为 0 至 100");
        if (count == 0) return new PillUse(player.getId(), 0, List.of());
        DoseLimit limit = limit(realm, view.require("items", code), code, hasNext);
        if (limit.reason() != null) throw new BusinessException(409, limit.reason().message);
        if (count > limit.effectivePills())
            throw new BusinessException(409, "超过当前境界的丹药有效上限（" + limit.effectivePills() + " 颗）");
        var stacks = jdbc.query("SELECT id,quantity FROM player_items WHERE player_id=? AND item_code=? AND category='ELIXIR' AND status='BAG' ORDER BY id FOR UPDATE",
                (rs, row) -> new Stack(rs.getLong(1), rs.getLong(2)), player.getId(), code);
        if (stacks.stream().mapToLong(Stack::quantity).sum() < count)
            throw new BusinessException(409, UnavailableReason.OUT_OF_STOCK.message);
        return new PillUse(player.getId(), count, stacks);
    }

    private record Stack(long id, long quantity) {}

    public static final class PillUse {
        private final long playerId;
        private final int count;
        private final List<Stack> stacks;

        private PillUse(long playerId, int count, List<Stack> stacks) {
            this.playerId = playerId;
            this.count = count;
            this.stacks = stacks;
        }

        public void consume(JdbcTemplate jdbc, Instant now) {
            int remaining = count;
            for (Stack stack : stacks) {
                int used = (int) Math.min(stack.quantity(), remaining);
                if (used == stack.quantity()) jdbc.update("DELETE FROM player_items WHERE id=? AND player_id=?", stack.id(), playerId);
                else jdbc.update("UPDATE player_items SET quantity=quantity-?,version=version+1,updated_at=? WHERE id=? AND player_id=?", used, Timestamp.from(now), stack.id(), playerId);
                remaining -= used;
                if (remaining == 0) return;
            }
        }
    }
}
