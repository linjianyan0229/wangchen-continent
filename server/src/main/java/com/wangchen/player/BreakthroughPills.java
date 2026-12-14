package com.wangchen.player;

import com.fasterxml.jackson.databind.JsonNode;
import com.wangchen.common.BusinessException;
import com.wangchen.gamedata.GameDataRegistry;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;

/** Shared authoritative pill policy for breakthroughs and lightning gates. */
public final class BreakthroughPills {
    public static final List<String> CODES = List.of("elixir_breakthrough", "elixir_yuanying", "elixir_huashen", "elixir_dujie");
    private BreakthroughPills() {}
    public static String code(String requested) {
        String code = requested == null ? CODES.getFirst() : requested;
        if (!CODES.contains(code)) throw new BusinessException(400, "请选择有效的破境丹药");
        return code;
    }
    public static BigDecimal bonus(String code, int order) {
        return new BigDecimal(switch (code(code)) {
            case "elixir_breakthrough" -> order <= 6 ? "0.20" : order <= 9 ? "0.10" : "0";
            case "elixir_yuanying" -> order <= 9 ? "0.22" : order <= 12 ? "0.10" : "0";
            case "elixir_huashen" -> order <= 12 ? "0.20" : "0.10";
            default -> "0.25";
        });
    }
    public static BigDecimal rate(JsonNode realm, String code, int count) {
        BigDecimal added = bonus(code, realm.path("order").asInt()).multiply(BigDecimal.valueOf(count));
        return realm.path("breakthroughRate").decimalValue()
                .add(added.min(realm.path("pillBonusCap").decimalValue()))
                .min(realm.path("order").asInt() <= 3 ? BigDecimal.ONE : new BigDecimal("0.95"));
    }
    public static long count(JdbcTemplate jdbc, long playerId, String code) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(quantity),0) FROM player_items WHERE player_id=? AND item_code=? AND category='ELIXIR' AND status='BAG'", Long.class, playerId, code);
    }
    public static void consume(JdbcTemplate jdbc, GameDataRegistry.ReadView view, PlayerEntity player, String code, int count, Instant now) {
        code(code);
        if (count < 0 || count > 100) throw new BusinessException(400, "破境丹数量须为 0 至 100");
        if (count == 0) return;
        if (player.getRealmOrder() < view.require("items", code).path("requiredRealmOrder").asInt(1))
            throw new BusinessException(409, "境界不足，无法服用此破境丹");
        if (bonus(code, player.getRealmOrder()).signum() == 0) throw new BusinessException(409, "此丹对当前境界已无效");
        var stacks = jdbc.query("SELECT id,quantity FROM player_items WHERE player_id=? AND item_code=? AND category='ELIXIR' AND status='BAG' ORDER BY id FOR UPDATE",
                (rs, row) -> new long[]{rs.getLong(1), rs.getLong(2)}, player.getId(), code);
        if (stacks.stream().mapToLong(s -> s[1]).sum() < count) throw new BusinessException(409, "破境丹不足");
        int remaining = count;
        for (long[] stack : stacks) {
            int used = (int) Math.min(stack[1], remaining);
            if (used == stack[1]) jdbc.update("DELETE FROM player_items WHERE id=? AND player_id=?", stack[0], player.getId());
            else jdbc.update("UPDATE player_items SET quantity=quantity-?,version=version+1,updated_at=? WHERE id=? AND player_id=?", used, Timestamp.from(now), stack[0], player.getId());
            remaining -= used;
            if (remaining == 0) return;
        }
    }
}
