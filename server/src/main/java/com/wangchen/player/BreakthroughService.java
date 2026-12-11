package com.wangchen.player;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.chat.SystemMessageService;
import org.springframework.beans.factory.annotation.Autowired;
import com.wangchen.gamedata.GameDataRegistry;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BreakthroughService {
    private final PlayerAccess access;
    private final PlayerStatCalculator calculator;
    private final PlayerService players;
    private final JdbcTemplate jdbc;
    private final GameDataRegistry data;
    private final TimeProvider time;
    private final BreakthroughRoll roll;
    private final ObjectMapper json;
    private SystemMessageService systemMessages;

    @Autowired(required = false)
    public void setSystemMessages(SystemMessageService systemMessages) { this.systemMessages = systemMessages; }

    public BreakthroughService(PlayerAccess access, PlayerStatCalculator calculator, PlayerService players,
            JdbcTemplate jdbc, GameDataRegistry data, TimeProvider time, BreakthroughRoll roll, ObjectMapper json) {
        this.access = access; this.calculator = calculator; this.players = players; this.jdbc = jdbc;
        this.data = data; this.time = time; this.roll = roll; this.json = json;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> preview() {
        PlayerEntity player = access.lockCurrent();
        var configuration = data.readView();
        JsonNode realm = configuration.require("realms", player.getRealmCode());
        JsonNode next = nextRealm(player.getRealmOrder(), configuration);
        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("currentRealm", realm); preview.put("nextRealm", next);
        preview.put("expRequired", realm.path("expRequired").longValue());
        preview.put("baseRate", realm.path("breakthroughRate").decimalValue());
        preview.put("pillBonus", pillBonus(configuration)); preview.put("pillsOwned", pillCount(player.getId()));
        preview.put("failureExpLoss", failureLoss(realm));
        preview.put("ready", next != null && player.getExp() >= realm.path("expRequired").longValue());
        preview.put("stats", next == null ? null : calculator.calculate(player.getId(), next.path("code").asText(), configuration));
        return preview;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> breakthrough(Integer requestedPills) {
        int pills = requestedPills == null ? 0 : requestedPills;
        if (pills < 0 || pills > 100) throw new BusinessException(400, "破境丹数量须为 0 至 100");
        PlayerEntity player = access.lockCurrent();
        access.requireNoBattle(player);
        var configuration = data.readView();
        JsonNode current = configuration.require("realms", player.getRealmCode());
        JsonNode next = nextRealm(player.getRealmOrder(), configuration);
        if (next == null) throw new BusinessException(409, "已达当前版本最高境界");
        long required = current.path("expRequired").longValue();
        if (player.getExp() < required) throw new BusinessException(409, "修为不足，请先收功修炼");
        if (pills > pillCount(player.getId())) throw new BusinessException(409, "破境丹不足");
        BigDecimal rate = current.path("breakthroughRate").decimalValue()
                .add(pillBonus(configuration).multiply(BigDecimal.valueOf(pills))).min(BigDecimal.ONE);
        Instant now = time.now();
        consumePills(player.getId(), pills, now);
        boolean success = roll.nextDouble() < rate.doubleValue();
        long spent = success ? required : failureLoss(current);
        int oldOrder = player.getRealmOrder();
        player.setExp(player.getExp() - spent);
        if (success) {
            player.setRealmCode(next.path("code").asText());
            player.setRealmOrder(next.path("order").asInt());
        }
        jdbc.update("""
                UPDATE players SET exp = ?, realm_code = ?, realm_order = ?, version = version + 1
                WHERE id = ?
                """, player.getExp(), player.getRealmCode(), player.getRealmOrder(), player.getId());
        if (success) calculator.recalculate(player, true, configuration);
        List<Map<String, Object>> unlocked = new ArrayList<>();
        if (success) {
            for (JsonNode region : (JsonNode) configuration.bundle().get("regions")) {
                int order = region.path("requiredRealmOrder").asInt();
                if ("OPEN_WORLD".equals(region.path("type").asText()) && order > oldOrder && order <= player.getRealmOrder())
                    unlocked.add(Map.of("code", region.path("code").asText(), "name", region.path("name").asText()));
            }
            String announcement = player.getDaoName() + "破境成功，踏入" + next.path("name").asText() + "！";
            if (systemMessages != null) systemMessages.announce(announcement);
            else jdbc.update("""
                    INSERT INTO chat_messages (channel, sender_id, sender_name, content, created_at)
                    VALUES ('SYSTEM', NULL, '天道传闻', ?, ?)
                    """, announcement, Timestamp.from(now));
        }
        List<Map<String, Object>> changes = new ArrayList<>();
        if (pills > 0) changes.add(Map.of("itemCode", "elixir_breakthrough", "quantity", -pills));
        changes.add(Map.of("expDelta", -spent, "success", success, "realmCode", player.getRealmCode(), "successRate", rate));
        jdbc.update("""
                INSERT INTO economy_logs (player_id, source_type, delta_stones, item_changes, created_at)
                VALUES (?, 'BREAKTHROUGH', 0, CAST(? AS jsonb), ?)
                """, player.getId(), encode(changes), Timestamp.from(now));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", success); result.put("realmCode", player.getRealmCode());
        result.put("expLost", success ? 0L : spent); result.put("expSpent", success ? spent : 0L);
        result.put("pillsUsed", pills); result.put("successRate", rate); result.put("unlockedRegions", unlocked);
        result.put("message", success ? "破境成功，已踏入" + next.path("name").asText() + "。"
                : "破境未成，损失修为 " + spent + "，服用的破境丹已消耗。");
        result.put("player", players.me());
        return result;
    }

    private JsonNode nextRealm(int order, GameDataRegistry.ReadView configuration) {
        for (JsonNode realm : (JsonNode) configuration.bundle().get("realms"))
            if (realm.path("order").asInt() == order + 1) return realm;
        return null;
    }

    private BigDecimal pillBonus(GameDataRegistry.ReadView configuration) {
        return configuration.require("items", "elixir_breakthrough").path("breakthroughBonus").decimalValue();
    }

    private long pillCount(long playerId) {
        Long count = jdbc.queryForObject("""
                SELECT COALESCE(SUM(quantity), 0) FROM player_items
                WHERE player_id = ? AND item_code = 'elixir_breakthrough' AND status = 'BAG' AND category = 'ELIXIR'
                """, Long.class, playerId);
        return count == null ? 0 : count;
    }

    private void consumePills(long playerId, int count, Instant now) {
        if (count == 0) return;
        var stacks = jdbc.query("""
                SELECT id, quantity FROM player_items WHERE player_id = ? AND item_code = 'elixir_breakthrough'
                    AND status = 'BAG' AND category = 'ELIXIR' ORDER BY id FOR UPDATE
                """, (rs, row) -> new Stack(rs.getLong("id"), rs.getInt("quantity")), playerId);
        int remaining = count;
        for (Stack stack : stacks) {
            int used = Math.min(stack.quantity(), remaining);
            if (used == stack.quantity()) jdbc.update("DELETE FROM player_items WHERE id = ? AND player_id = ?", stack.id(), playerId);
            else jdbc.update("UPDATE player_items SET quantity = quantity - ?, version = version + 1, updated_at = ? WHERE id = ? AND player_id = ?",
                    used, Timestamp.from(now), stack.id(), playerId);
            remaining -= used;
            if (remaining == 0) return;
        }
        throw new BusinessException(409, "破境丹不足");
    }

    private static long failureLoss(JsonNode realm) {
        return Math.max(1, BigDecimal.valueOf(realm.path("expRequired").longValue())
                .multiply(new BigDecimal("0.10")).setScale(0, RoundingMode.CEILING).longValueExact());
    }

    private String encode(Object value) {
        try { return json.writeValueAsString(value); }
        catch (JsonProcessingException e) { throw new IllegalStateException("Cannot serialize breakthrough audit", e); }
    }

    private record Stack(long id, int quantity) { }
}
