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
        preview.put("breakthroughStones", realm.path("breakthroughStones").asLong(0));
        preview.put("baseRate", realm.path("breakthroughRate").decimalValue());
        preview.put("pillBonus", BreakthroughPills.bonus("elixir_breakthrough", player.getRealmOrder()));
        preview.put("pillsOwned", BreakthroughPills.count(jdbc, player.getId(), "elixir_breakthrough"));
        preview.put("pillOptions", BreakthroughPills.CODES.stream().map(code -> Map.of(
                "code", code, "name", configuration.require("items", code).path("name").asText(),
                "owned", BreakthroughPills.count(jdbc, player.getId(), code),
                "bonus", BreakthroughPills.bonus(code, player.getRealmOrder()),
                "requiredRealmOrder", configuration.require("items", code).path("requiredRealmOrder").asInt(1))).toList());
        preview.put("failureExpLoss", failureLoss(realm));
        preview.put("requiresTribulation", realm.has("tribulation"));
        preview.put("ready", access.canStartBreakthrough(player) && next != null && player.getExp() >= realm.path("expRequired").longValue()
                && player.getSpiritStones() >= realm.path("breakthroughStones").asLong());
        preview.put("stats", next == null ? null : calculator.calculate(player.getId(), next.path("code").asText(), configuration));
        return preview;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> breakthrough(Integer requestedPills) {
        return breakthrough(requestedPills, "elixir_breakthrough");
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> breakthrough(Integer requestedPills, String requestedCode) {
        String pillCode = BreakthroughPills.code(requestedCode);
        int pills = requestedPills == null ? 0 : requestedPills;
        if (pills < 0 || pills > 100) throw new BusinessException(400, "破境丹数量须为 0 至 100");
        PlayerEntity player = access.lockCurrent();
        access.requireNoBattle(player);
        var configuration = data.readView();
        JsonNode current = configuration.require("realms", player.getRealmCode());
        if (current.has("tribulation")) throw new BusinessException(409, "此境界需先通过交互式渡雷劫，请使用天劫入口");
        JsonNode next = nextRealm(player.getRealmOrder(), configuration);
        if (next == null) throw new BusinessException(409, "已达当前版本最高境界");
        long required = current.path("expRequired").longValue();
        if (player.getExp() < required) throw new BusinessException(409, "修为不足，请先收功修炼");
        long stoneCost = current.path("breakthroughStones").asLong(0);
        if (player.getSpiritStones() < stoneCost) throw new BusinessException(409, "叩关灵石不足");
        BigDecimal rate = BreakthroughPills.rate(current, pillCode, pills);
        Instant now = time.now();
        BreakthroughPills.consume(jdbc, configuration, player, pillCode, pills, now);
        boolean success = roll.nextDouble() < rate.doubleValue();
        long spent = success ? required : failureLoss(current);
        player.setSpiritStones(player.getSpiritStones() - stoneCost);
        int oldOrder = player.getRealmOrder();
        player.setExp(player.getExp() - spent);
        if (success) {
            player.setRealmCode(next.path("code").asText());
            player.setRealmOrder(next.path("order").asInt());
        }
        jdbc.update("""
                UPDATE players SET exp = ?, spirit_stones = ?, realm_code = ?, realm_order = ?, version = version + 1
                WHERE id = ?
                """, player.getExp(), player.getSpiritStones(), player.getRealmCode(), player.getRealmOrder(), player.getId());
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
        if (pills > 0) changes.add(Map.of("itemCode", pillCode, "quantity", -pills));
        changes.add(Map.of("expDelta", -spent, "spiritStonesDelta", -stoneCost, "success", success,
                "realmCode", player.getRealmCode(), "successRate", rate));
        jdbc.update("""
                INSERT INTO economy_logs (player_id, source_type, delta_stones, item_changes, created_at)
                VALUES (?, 'BREAKTHROUGH', ?, CAST(? AS jsonb), ?)
                """, player.getId(), -stoneCost, encode(changes), Timestamp.from(now));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", success); result.put("realmCode", player.getRealmCode());
        result.put("expLost", success ? 0L : spent); result.put("expSpent", success ? spent : 0L);
        result.put("pillsUsed", pills); result.put("successRate", rate); result.put("unlockedRegions", unlocked);
        result.put("message", success ? "破境成功，已踏入" + next.path("name").asText() + "。"
                : "破境未成，损失修为 " + spent + (pills > 0 ? "，消耗破境丹 " + pills + " 颗。" : "。"));
        result.put("player", players.me());
        return result;
    }

    private JsonNode nextRealm(int order, GameDataRegistry.ReadView configuration) {
        for (JsonNode realm : (JsonNode) configuration.bundle().get("realms"))
            if (realm.path("order").asInt() == order + 1) return realm;
        return null;
    }

    private static long failureLoss(JsonNode realm) {
        return Math.max(1, BigDecimal.valueOf(realm.path("expRequired").longValue())
                .multiply(BigDecimal.valueOf(realm.path("failureExpLossRatio").asDouble(0.10)))
                .setScale(0, RoundingMode.CEILING).longValueExact());
    }

    private String encode(Object value) {
        try { return json.writeValueAsString(value); }
        catch (JsonProcessingException e) { throw new IllegalStateException("Cannot serialize breakthrough audit", e); }
    }
}
