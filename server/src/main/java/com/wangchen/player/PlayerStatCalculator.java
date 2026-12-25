package com.wangchen.player;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.item.EquipmentEffects;
import com.wangchen.skill.CultivationEffects;
import com.wangchen.skill.CultivationLevel;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Rebuilds stats from their sources, so repeated equip/unequip cannot compound bonuses. */
@Component
public class PlayerStatCalculator {
    private static final List<String> FIELDS = List.of("maxHp", "maxMp", "atk", "def", "spd");
    private final JdbcTemplate jdbc;
    private final GameDataRegistry data;
    private final ObjectMapper json;

    public PlayerStatCalculator(JdbcTemplate jdbc, GameDataRegistry data, ObjectMapper json) {
        this.jdbc = jdbc; this.data = data; this.json = json;
    }

    public Stats calculate(long playerId, String realmCode) {
        return calculate(playerId, realmCode, data.readView());
    }

    public Stats calculate(long playerId, String realmCode, GameDataRegistry.ReadView configuration) {
        JsonNode base = configuration.require("realms", realmCode).path("baseStats");
        Map<String, Long> values = new LinkedHashMap<>();
        for (String field : FIELDS) values.put(field, base.path(field).longValue());
        var equipment = jdbc.query("SELECT item_code, extra_data FROM player_items WHERE player_id = ? AND status = 'EQUIPPED'",
                (rs, row) -> Map.of("code", rs.getString("item_code"), "extra", rs.getString("extra_data")), playerId);
        var equipped = new ArrayList<JsonNode>();
        for (var item : equipment) {
            JsonNode config = configuration.require("items", item.get("code"));
            if (!"EQUIP".equals(config.path("category").asText()))
                throw new IllegalStateException("Invalid equipped item category");
            equipped.add(config);
            JsonNode extra;
            try { extra = json.readTree(item.get("extra")); }
            catch (java.io.IOException e) { throw new IllegalStateException("Invalid equipment metadata", e); }
            int enhanceLevel = extraLevel(extra);
            for (String field : FIELDS) {
                long baseValue = config.path("baseStats").path(field).asLong(0);
                add(values, field, enhancedBase(baseValue, enhanceLevel));
            }
            for (JsonNode affix : extra.path("affixes")) {
                String field = affix.path("stat").asText();
                if (!FIELDS.contains(field) || !affix.path("value").isIntegralNumber()
                        || affix.path("value").asLong() < 0)
                    throw new IllegalStateException("Invalid persisted equipment affix");
                add(values, field, affix.path("value").longValue());
            }
        }
        var elixirUsage = jdbc.query("SELECT item_code, used_count FROM player_elixir_usage WHERE player_id = ?",
                (rs, row) -> Map.entry(rs.getString("item_code"), rs.getInt("used_count")), playerId);
        for (var usage : elixirUsage) {
            JsonNode stats = configuration.require("items", usage.getKey()).path("useEffect").path("stats");
            stats.fields().forEachRemaining(field -> add(values, field.getKey(),
                    Math.multiplyExact(field.getValue().longValue(), usage.getValue())));
        }
        CultivationEffects.main(jdbc, playerId).ifPresent(main -> {
            JsonNode bonus = configuration.require("skills", main.code()).path("passiveBonus");
            for (String field : FIELDS)
                add(values, field, CultivationLevel.scaleFlat(bonus.path(field + "Flat").asLong(), main.level()));
        });
        // Apply set percentages once to all flat sources, before spirit root adjustments.
        var effects = EquipmentEffects.of(equipped, code -> configuration.require("sets", code));
        for (String field : FIELDS)
            add(values, field, Math.round(values.get(field) * effects.statPercent(field)));
        String root = jdbc.queryForObject("SELECT spirit_root FROM players WHERE id=?", String.class, playerId);
        for (String field : FIELDS) values.put(field, rootStat(root, field, values.get(field)));
        try {
            return new Stats(Math.toIntExact(values.get("maxHp")), Math.toIntExact(values.get("maxMp")),
                    Math.toIntExact(values.get("atk")), Math.toIntExact(values.get("def")), Math.toIntExact(values.get("spd")));
        } catch (ArithmeticException e) { throw new BusinessException(409, "角色属性超出上限"); }
    }

    public static long enhancedBase(long base, int level) {
        if (base <= 0 || level <= 0) return base;
        return Math.addExact(base, Math.max(level, Math.round(base * level * 0.08d)));
    }

    private static int extraLevel(JsonNode node) {
        int level = node.path("enhanceLevel").asInt(0);
        if (level < 0 || level > EquipmentEffects.MAX_ENHANCEMENT) throw new IllegalStateException("Invalid equipment enhance level");
        return level;
    }

    /** Caller holds player lock within a transaction; only breakthrough restores vitals. */
    public Stats recalculate(PlayerEntity player, boolean restoreVitals) {
        return recalculate(player, restoreVitals, data.readView());
    }

    public Stats recalculate(PlayerEntity player, boolean restoreVitals, GameDataRegistry.ReadView configuration) {
        Stats stats = calculate(player.getId(), player.getRealmCode(), configuration);
        int hp = restoreVitals ? stats.maxHp() : Math.min(player.getHp(), stats.maxHp());
        int mp = restoreVitals ? stats.maxMp() : Math.min(player.getMp(), stats.maxMp());
        jdbc.update("""
                UPDATE players SET hp = ?, max_hp = ?, mp = ?, max_mp = ?, atk = ?, def = ?,
                    spd = ?, version = version + 1 WHERE id = ?
                """, hp, stats.maxHp(), mp, stats.maxMp(), stats.atk(), stats.def(), stats.spd(), player.getId());
        player.setHp(hp); player.setMaxHp(stats.maxHp()); player.setMp(mp); player.setMaxMp(stats.maxMp());
        player.setAtk(stats.atk()); player.setDef(stats.def()); player.setSpd(stats.spd());
        return stats;
    }

    static long rootStat(String root, String field, long base) {
        if ("WIND".equals(root) && field.equals("spd"))
            return base == 0 ? 0 : base + Math.max(2, Math.round(base * 0.06));
        int percent = switch (root + ":" + field) {
            case "METAL:atk" -> 3;
            case "EARTH:def" -> 6;
            case "WATER:maxMp" -> 8;
            default -> 0;
        };
        return percent == 0 || base == 0 ? base : base + Math.max(1, Math.round(base * (percent / 100.0)));
    }

    private static void add(Map<String, Long> values, String field, long value) {
        try { values.put(field, Math.addExact(values.get(field), value)); }
        catch (ArithmeticException e) { throw new BusinessException(409, "角色属性超出上限"); }
    }

    public record Stats(int maxHp, int maxMp, int atk, int def, int spd) { }
}
