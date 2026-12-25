package com.wangchen.forge;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wangchen.chat.SystemMessageService;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.item.EquipmentAffixGenerator;
import static com.wangchen.item.EquipmentEffects.MAX_ENHANCEMENT;
import com.wangchen.player.PlayerAccess;
import com.wangchen.player.PlayerEntity;
import com.wangchen.player.PlayerStatCalculator;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

@Service
@Transactional
public class ForgeService {
    private static final int[] BASE_STONES = {0, 40, 70, 110, 180, 260, 380, 550, 780, 1100, 1550, 2100, 2800};
    private static final int[] BASE_RATES = {0, 100, 90, 80, 70, 60, 50, 42, 34, 26, 20, 16, 12};
    private static final int[] BLESSING = {0, 0, 10, 10, 10, 10, 10, 12, 12, 12, 14, 16, 18};
    private static final Map<String, Double> RARITY_MULTIPLIER =
            Map.of("COMMON", .5, "UNCOMMON", .8, "RARE", 1d, "EPIC", 1.5, "LEGENDARY", 2.2);
    private final JdbcTemplate jdbc;
    private final GameDataRegistry data;
    private final ObjectMapper json;
    private final PlayerAccess access;
    private final PlayerStatCalculator stats;
    private final SystemMessageService system;
    private final TimeProvider time;
    private final EquipmentAffixGenerator affixes;

    public ForgeService(
            JdbcTemplate jdbc,
            GameDataRegistry data,
            ObjectMapper json,
            PlayerAccess access,
            PlayerStatCalculator stats,
            SystemMessageService system,
            TimeProvider time) {
        this.jdbc = jdbc;
        this.data = data;
        this.json = json;
        this.access = access;
        this.stats = stats;
        this.system = system;
        this.time = time;
        this.affixes = new EquipmentAffixGenerator(json);
    }

    public record ForgeCost(long spiritStones, Map<String, Integer> materials) {}

    public record ForgeAffix(String code, String name, String stat, int value) {}

    public record ForgePreview(
            int targetLevel,
            int successRate,
            int blessingGain,
            ForgeCost cost,
            Map<String, Long> stats,
            boolean unlockSlot) {}

    public record ForgeItem(
            long itemId,
            String itemCode,
            String name,
            String rarity,
            String status,
            int enhanceLevel,
            int enhanceBlessing,
            List<ForgeAffix> affixes,
            List<ForgeAffix> pendingAffixes,
            Map<String, Long> stats,
            ForgePreview next,
            ForgeCost reforge,
            ForgeCost lockedReforge) {}

    public record ForgeInfo(
            long spiritStones, Map<String, Long> materials, List<ForgeItem> items) {}

    public record ForgeResult(
            boolean success,
            long itemId,
            int enhanceLevel,
            int enhanceBlessing,
            int successRate,
            long spiritStones,
            List<ForgeAffix> affixes,
            List<ForgeAffix> pendingAffixes,
            List<ForgeAffix> beforeAffixes,
            Map<String, Long> stats,
            String message) {}

    public ForgeInfo info() {
        var player = access.lockCurrent();
        var items =
                jdbc.query(
                        """
SELECT id,item_code,status,extra_data FROM player_items WHERE player_id=? AND status IN ('BAG','EQUIPPED')
    AND category='EQUIP' AND quantity=1 ORDER BY status DESC, id
""",
                        (rs, row) ->
                                view(
                                        rs.getLong("id"),
                                        rs.getString("item_code"),
                                        rs.getString("status"),
                                        read(rs.getString("extra_data"))),
                        player.getId());
        Map<String, Long> materials = new LinkedHashMap<>();
        for (String code :
                List.of(
                        "mat_reforge_stone",
                        "mat_monster_core",
                        "mat_thunder_wood",
                        "mat_star_sand",
                        "mat_chaos_crystal",
                        "mat_jade_marrow",
                        "mat_frost_lotus",
                        "mat_phoenix_feather",
                        "mat_immortal_jade")) materials.put(code, 0L);
        jdbc.query(
                "SELECT item_code,sum(quantity) FROM player_items WHERE player_id=? AND"
                    + " status='BAG' AND category='MATERIAL' GROUP BY item_code",
                rs -> {
                    materials.replace(rs.getString(1), rs.getLong(2));
                },
                player.getId());
        return new ForgeInfo(player.getSpiritStones(), materials, items);
    }

    private List<ForgeAffix> list(JsonNode node) {
        return node.isArray() ? List.of(json.convertValue(node, ForgeAffix[].class)) : List.of();
    }

    private static Map<String, Long> baseStats(JsonNode config, int level) {
        Map<String, Long> result = new LinkedHashMap<>();
        config.path("baseStats")
                .fields()
                .forEachRemaining(
                        e ->
                                result.put(
                                        e.getKey(),
                                        PlayerStatCalculator.enhancedBase(
                                                e.getValue().asLong(), level)));
        return result;
    }

    private ForgeItem view(long id, String code, String status, JsonNode extra) {
        JsonNode config = config(code);
        int level = level(extra), target = level + 1;
        var next =
                level == MAX_ENHANCEMENT
                        ? null
                        : new ForgePreview(
                                target,
                                rate(target, extra),
                                BLESSING[target],
                                enhanceCost(config, target),
                                baseStats(config, target),
                                target == 6 && isHighTier(config));
        return new ForgeItem(
                id,
                code,
                config.path("name").asText(),
                config.path("rarity").asText(),
                status,
                level,
                blessing(extra),
                list(extra.path("affixes")),
                list(extra.path("pendingAffixes")),
                baseStats(config, level),
                next,
                reforgeCost(config, false),
                reforgeCost(config, true));
    }

    private static int rate(int target, JsonNode extra) {
        return Math.min(100, BASE_RATES[target] + blessing(extra));
    }

    boolean attempt(JsonNode config, ObjectNode extra, int roll) {
        if (extra.hasNonNull("pendingAffixes")) throw new BusinessException(409, "请先确认洗练结果");
        int target = level(extra) + 1;
        if (target > MAX_ENHANCEMENT) throw new BusinessException(409, "法器已至满级");
        boolean success = roll < rate(target, extra);
        extra.put("enhanceLevel", success ? target : target - 1)
                .put("enhanceBlessing", success ? 0 : blessing(extra) + BLESSING[target]);
        if (success && target == 6 && isHighTier(config)) {
            var slots = extra.withArray("affixes");
            while (slots.size() < 2) slots.add(affixes.rollDistinct(config, slots));
        }
        return success;
    }

    public ForgeResult enhance(long itemId) {
        var player = access.lockCurrent();
        access.requireNoBattle(player);
        Item item = lockItem(player.getId(), itemId);
        var config = config(item.code());
        var extra = affixes.initialize(config, item.extra());
        int level = level(extra);
        boolean success = attempt(config, extra, ThreadLocalRandom.current().nextInt(100));
        int rate = rate(level + 1, item.extra());
        var cost = enhanceCost(config, level + 1);
        charge(player, cost);
        save(
                player,
                item,
                extra,
                "ENHANCE",
                success,
                cost,
                Map.of("rate", rate, "blessing", blessing(extra)));
        if (success && level == 8)
            system.announce(
                    "【神兵大成】道友【"
                            + player.getDaoName()
                            + "】将【"
                            + config.path("name").asText()
                            + "】淬炼至 +9！");
        if (success && level + 1 == MAX_ENHANCEMENT)
            system.announce("【仙兵证道】道友【" + player.getDaoName() + "】将【"
                    + config.path("name").asText() + "】注灵至 +12！");
        return result(
                player,
                item,
                extra,
                success,
                rate,
                success ? "淬炼成功，法器灵光更盛。" : "淬炼未成，炉火祝福 +" + BLESSING[level + 1] + "%");
    }

    ArrayNode preview(JsonNode config, ObjectNode extra, Integer lockIndex) {
        ArrayNode current = extra.withArray("affixes");
        if (extra.hasNonNull("pendingAffixes")) throw new BusinessException(409, "请先确认或放弃当前洗练结果");
        if (lockIndex != null && (current.size() != 2 || lockIndex < 0 || lockIndex > 1))
            throw new BusinessException(400, "仅双词条装备可锁定一个已有词条");
        var next = json.createArrayNode();
        if (lockIndex != null) {
            next.add(current.get(lockIndex));
            next.insert(1 - lockIndex, affixes.rollDistinct(config, next));
        } else {
            for (int i = 0; i < Math.max(1, current.size()); i++)
                next.add(affixes.rollDistinct(config, next));
        }
        extra.set("pendingAffixes", next);
        return next;
    }

    public ForgeResult reforge(long itemId, Integer lockIndex) {
        var player = access.lockCurrent();
        access.requireNoBattle(player);
        var item = lockItem(player.getId(), itemId);
        var config = config(item.code());
        var extra = affixes.initialize(config, item.extra());
        preview(config, extra, lockIndex);
        var cost = reforgeCost(config, lockIndex != null);
        charge(player, cost);
        save(
                player,
                item,
                extra,
                "REFORGE_ROLL",
                true,
                cost,
                Map.of("lockIndex", lockIndex == null ? -1 : lockIndex));
        return result(player, item, extra, true, 0, "新词条已生成，请确认是否替换。");
    }

    static void apply(ObjectNode extra, boolean accept) {
        var pending = extra.path("pendingAffixes");
        if (!pending.isArray() || pending.isEmpty()) throw new BusinessException(409, "没有待确认的洗练结果");
        if (accept) extra.set("affixes", pending);
        extra.putNull("pendingAffixes");
    }

    public ForgeResult confirm(long itemId, boolean accept) {
        var player = access.lockCurrent();
        access.requireNoBattle(player);
        var item = lockItem(player.getId(), itemId);
        var extra = affixes.initialize(config(item.code()), item.extra());
        apply(extra, accept);
        save(
                player,
                item,
                extra,
                "REFORGE_APPLY",
                accept,
                new ForgeCost(0, Map.of()),
                Map.of("accepted", accept));
        return result(player, item, extra, accept, 0, accept ? "新词条已替换到法器。" : "已保留原词条。");
    }

    private ForgeResult result(
            PlayerEntity player,
            Item item,
            JsonNode extra,
            boolean success,
            int rate,
            String message) {
        return new ForgeResult(
                success,
                item.id(),
                level(extra),
                blessing(extra),
                rate,
                player.getSpiritStones(),
                list(extra.path("affixes")),
                list(extra.path("pendingAffixes")),
                list(item.extra().path("affixes")),
                baseStats(config(item.code()), level(extra)),
                message);
    }

    private void save(
            PlayerEntity p,
            Item item,
            ObjectNode extra,
            String action,
            boolean success,
            ForgeCost cost,
            Object details) {
        var now = Timestamp.from(time.now());
        jdbc.update(
                "UPDATE player_items SET extra_data=CAST(? AS jsonb),version=version+1,updated_at=?"
                    + " WHERE id=?",
                text(extra),
                now,
                item.id());
        var detail =
                Map.of(
                        "materials",
                        cost.materials(),
                        "before",
                        item.extra(),
                        "after",
                        extra,
                        "result",
                        details);
        jdbc.update(
                """
INSERT INTO item_forge_logs(player_id,player_item_id,item_code,action_type,success,before_level,after_level,delta_stones,detail_json,created_at)
VALUES (?,?,?,?,?,?,?,?,CAST(? AS jsonb),?)
""",
                p.getId(),
                item.id(),
                item.code(),
                action,
                success,
                level(item.extra()),
                level(extra),
                -cost.spiritStones(),
                text(detail),
                now);
        if ("EQUIPPED".equals(item.status())
                && !action.equals("REFORGE_ROLL")
                && (success || !item.extra().has("affixes"))) stats.recalculate(p, false);
    }

    private void charge(PlayerEntity player, ForgeCost cost) {
        if (player.getSpiritStones() < cost.spiritStones())
            throw new BusinessException(409, "灵石不足");
        consumeMaterials(player.getId(), cost.materials());
        jdbc.update(
                "UPDATE players SET spirit_stones=spirit_stones-?,version=version+1 WHERE id=?",
                cost.spiritStones(),
                player.getId());
        player.setSpiritStones(player.getSpiritStones() - cost.spiritStones());
    }

    static ForgeCost enhanceCost(JsonNode config, int target) {
        Map<String, Integer> materials = new LinkedHashMap<>();
        switch (target) {
            case 1, 2, 3 -> materials.put("mat_monster_core", target + 1);
            case 4, 5 -> {
                materials.put("mat_thunder_wood", target - 2);
                materials.put("mat_jade_marrow", target - 3);
            }
            case 6, 7 -> {
                materials.put("mat_star_sand", target - 4);
                materials.put("mat_frost_lotus", target - 5);
            }
            case 8, 9 -> {
                materials.put("mat_star_sand", target - 5);
                materials.put("mat_chaos_crystal", target - 7);
                materials.put("mat_phoenix_feather", target - 7);
            }
            case 10, 11, 12 -> {
                materials.put("mat_chaos_crystal", target - 8);
                materials.put("mat_phoenix_feather", target - 8);
                materials.put("mat_immortal_jade", target - 9);
            }
            default -> throw new IllegalArgumentException("无效的淬炼目标等级");
        }
        long stones =
                Math.max(
                        1,
                        Math.round(
                                BASE_STONES[target]
                                        * RARITY_MULTIPLIER.getOrDefault(
                                                config.path("rarity").asText(), 1d)));
        return new ForgeCost(stones, materials);
    }

    static ForgeCost reforgeCost(JsonNode config, boolean locked) {
        String rarity = config.path("rarity").asText();
        long stones =
                switch (rarity) {
                    case "EPIC" -> 180;
                    case "LEGENDARY" -> 350;
                    default -> 60;
                };
        Map<String, Integer> materials = new LinkedHashMap<>();
        materials.put(
                "mat_reforge_stone",
                switch (rarity) {
                            case "EPIC", "LEGENDARY" -> 2;
                            default -> 1;
                        }
                        + (locked ? 1 : 0));
        if ("LEGENDARY".equals(rarity)) materials.put("mat_chaos_crystal", 1);
        return new ForgeCost(stones, materials);
    }

    private void consumeMaterials(long playerId, Map<String, Integer> required) {
        for (var entry : required.entrySet()) {
            int remaining = entry.getValue();
            var rows =
                    jdbc.query(
                            "SELECT id,quantity FROM player_items WHERE player_id=? AND item_code=?"
                                + " AND category='MATERIAL' AND status='BAG' ORDER BY id FOR"
                                + " UPDATE",
                            (rs, row) -> new Stack(rs.getLong("id"), rs.getInt("quantity")),
                            playerId,
                            entry.getKey());
            for (Stack stack : rows) {
                int take = Math.min(remaining, stack.quantity());
                if (take == stack.quantity())
                    jdbc.update("DELETE FROM player_items WHERE id=?", stack.id());
                else
                    jdbc.update(
                            "UPDATE player_items SET"
                                + " quantity=quantity-?,version=version+1,updated_at=? WHERE id=?",
                            take,
                            Timestamp.from(time.now()),
                            stack.id());
                remaining -= take;
                if (remaining == 0) break;
            }
            if (remaining > 0)
                throw new BusinessException(
                        409, "材料不足：" + config(entry.getKey()).path("name").asText());
        }
    }

    private Item lockItem(long playerId, long itemId) {
        var rows =
                jdbc.query(
                        "SELECT * FROM player_items WHERE id=? AND player_id=? AND quantity=1 FOR"
                            + " UPDATE",
                        (rs, row) ->
                                new Item(
                                        rs.getLong("id"),
                                        rs.getString("item_code"),
                                        rs.getString("category"),
                                        rs.getString("status"),
                                        read(rs.getString("extra_data"))),
                        itemId,
                        playerId);
        if (rows.isEmpty()) throw new BusinessException(404, "装备不存在或不属于当前角色");
        Item item = rows.getFirst();
        if (!"EQUIP".equals(item.category())
                || !("BAG".equals(item.status()) || "EQUIPPED".equals(item.status())))
            throw new BusinessException(409, "当前装备状态不可操作");
        return item;
    }

    private JsonNode config(String code) {
        return data.require("items", code);
    }

    private static boolean isHighTier(JsonNode config) {
        return Set.of("EPIC", "LEGENDARY").contains(config.path("rarity").asText());
    }

    private static int level(JsonNode extra) {
        int level = extra.path("enhanceLevel").asInt(0);
        if (level < 0 || level > MAX_ENHANCEMENT) throw new BusinessException(409, "装备淬炼等级无效");
        return level;
    }

    private static int blessing(JsonNode extra) {
        return extra.path("enhanceBlessing").asInt(0);
    }

    private String text(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("JSON 序列化失败", e);
        }
    }

    private JsonNode read(String value) {
        try {
            return json.readTree(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("装备附加数据无效", e);
        }
    }

    private record Item(long id, String code, String category, String status, JsonNode extra) {}

    private record Stack(long id, int quantity) {}
}
