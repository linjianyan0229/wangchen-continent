package com.wangchen.item;

import com.fasterxml.jackson.databind.JsonNode;
import com.wangchen.gamedata.GameDataRegistry;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.springframework.jdbc.core.JdbcTemplate;

/** Resolve worn items and cumulative set tiers against one configuration snapshot. */
public final class EquipmentEffects {
    public static final int MAX_ENHANCEMENT = 12;
    public record Shield(String code, String name, double personal, double team) {}

    private final Map<String, Double> stats = new HashMap<>();
    private final Map<String, Double> effects = new HashMap<>();
    private final List<Shield> shields = new ArrayList<>();

    private EquipmentEffects() {}

    public static EquipmentEffects worn(JdbcTemplate jdbc, long playerId, GameDataRegistry.ReadView view) {
        return worn(jdbc, playerId, code -> view.require("items", code), code -> view.require("sets", code));
    }

    public static EquipmentEffects worn(JdbcTemplate jdbc, long playerId,
                                        Function<String, JsonNode> items, Function<String, JsonNode> sets) {
        var codes = jdbc.queryForList("SELECT item_code FROM player_items WHERE player_id=? AND status='EQUIPPED'",
                String.class, playerId);
        return of(codes.stream().map(items).toList(), sets);
    }

    public static EquipmentEffects of(List<JsonNode> items, Function<String, JsonNode> sets) {
        var result = new EquipmentEffects();
        Map<String, Set<String>> slots = new HashMap<>();
        for (var item : items) {
            result.add(item, item.path("specialEffects"));
            if (item.has("setCode")) slots.computeIfAbsent(item.get("setCode").asText(), k -> new HashSet<>())
                    .add(item.path("equipSlot").asText());
        }
        slots.forEach((code, worn) -> {
            var set = sets.apply(code);
            for (var tier : set.path("bonuses")) {
                if (worn.size() < tier.path("pieces").asInt()) continue;
                tier.path("statPercent").fields().forEachRemaining(e ->
                        result.stats.merge(e.getKey(), e.getValue().asDouble(), Double::sum));
                result.add(set, tier.path("specialEffects"));
            }
        });
        return result;
    }

    private void add(JsonNode source, JsonNode bonus) {
        bonus.fields().forEachRemaining(e -> effects.merge(e.getKey(), e.getValue().asDouble(), Double::sum));
        double personal = bonus.path("battleStartShieldMaxHpRatio").asDouble();
        double team = bonus.path("teamStartShield").asDouble();
        if (personal > 0 || team > 0)
            shields.add(new Shield(source.path("code").asText(), source.path("name").asText(), personal, team));
    }

    public double statPercent(String field) { return stats.getOrDefault(field, 0d); }
    public double thunderReduction() { return Math.min(.50, effects.getOrDefault("thunderReduction", 0d)); }
    public double raidDamageBonus() { return effects.getOrDefault("raidDamageBonus", 0d); }
    public double tribulationDamageReduction() { return effects.getOrDefault("tribulationDamageReduction", 0d); }
    public List<Shield> shields() { return List.copyOf(shields); }
}
