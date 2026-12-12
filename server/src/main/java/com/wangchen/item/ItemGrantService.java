package com.wangchen.item;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.gamedata.GameDataRegistry;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** The caller must hold the player row lock and include grants and its audit in one transaction. */
@Service
public class ItemGrantService {
    private static final Set<String> CATEGORIES = Set.of("ELIXIR", "EQUIP", "MATERIAL", "TOKEN");
    static final Set<String> SLOTS = Set.of("WEAPON", "ARMOR", "ACCESSORY", "ARTIFACT");
    private final JdbcTemplate jdbc;
    private final GameDataRegistry gameData;
    private final ObjectMapper mapper;
    private final EquipmentAffixGenerator affixes;

    public ItemGrantService(JdbcTemplate jdbc, GameDataRegistry gameData, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.gameData = gameData;
        this.mapper = mapper;
        this.affixes = new EquipmentAffixGenerator(mapper);
    }

    public void grant(long playerId, String itemCode, int quantity, Instant now) {
        if (playerId <= 0 || quantity <= 0 || now == null) {
            throw new IllegalArgumentException("物品授予需有效角色、正数量和时间");
        }
        grant(playerId, itemCode, quantity, now, gameData.require("items", itemCode));
    }

    /** Battle loot uses the configuration version captured when the encounter started. */
    public void grant(long playerId, String itemCode, int quantity, Instant now, JsonNode config) {
        if (playerId <= 0 || quantity <= 0 || now == null || !itemCode.equals(config.path("code").asText()))
            throw new IllegalArgumentException("Invalid item grant snapshot");
        String category = config.path("category").asText();
        if (!CATEGORIES.contains(category)) throw new IllegalStateException("无效物品分类");
        Timestamp timestamp = Timestamp.from(now);
        if ("EQUIP".equals(category)) {
            String slot = config.path("equipSlot").asText();
            if (!SLOTS.contains(slot)) throw new IllegalStateException("无效装备槽位");
            for (int i = 0; i < quantity; i++) {
                jdbc.update("""
                        INSERT INTO player_items
                            (player_id, item_code, category, quantity, equip_slot, status, extra_data, updated_at)
                        VALUES (?, ?, 'EQUIP', 1, ?, 'BAG', CAST(? AS jsonb), ?)
                        """, playerId, itemCode, slot, json(affixes.initialize(config, null)), timestamp);
            }
            return;
        }
        stack(playerId, itemCode, category, quantity, mapper.createObjectNode(), timestamp);
    }

    /** Restore escrowed data verbatim, even for legacy equipment with no affixes. */
    public void restore(long playerId, StoredItem item, Instant now) {
        JsonNode config = gameData.require("items", item.itemCode());
        String category = config.path("category").asText();
        if (!CATEGORIES.contains(category)) throw new IllegalStateException("无效物品分类");
        if ("EQUIP".equals(category)) {
            String slot = config.path("equipSlot").asText();
            if (item.quantity() != 1 || !SLOTS.contains(slot)) throw new IllegalStateException("无效装备快照");
            jdbc.update("""
                    INSERT INTO player_items (player_id, item_code, category, quantity, equip_slot, extra_data, updated_at)
                    VALUES (?, ?, 'EQUIP', 1, ?, CAST(? AS jsonb), ?)
                    """, playerId, item.itemCode(), slot, json(item.extraData()), Timestamp.from(now));
        } else {
            stack(playerId, item.itemCode(), category, item.quantity(), item.extraData(), Timestamp.from(now));
        }
    }

    public record StoredItem(String itemCode, int quantity, JsonNode extraData) {
        public StoredItem {
            if (itemCode == null || itemCode.isBlank() || quantity <= 0 || extraData == null || !extraData.isObject())
                throw new IllegalArgumentException("无效物品快照");
        }
    }

    private void stack(long playerId, String itemCode, String category, int quantity, JsonNode extraData, Timestamp timestamp) {
        String extra = json(extraData);
        List<Long> stacks = jdbc.query("""
                SELECT id FROM player_items WHERE player_id = ? AND item_code = ? AND category = ?
                    AND status = 'BAG' AND extra_data = CAST(? AS jsonb)
                    ORDER BY id LIMIT 1 FOR UPDATE
                """, (rs, row) -> rs.getLong("id"), playerId, itemCode, category, extra);
        if (stacks.isEmpty()) {
            jdbc.update("""
                    INSERT INTO player_items (player_id, item_code, category, quantity, status, extra_data, updated_at)
                    VALUES (?, ?, ?, ?, 'BAG', CAST(? AS jsonb), ?)
                    """, playerId, itemCode, category, quantity, extra, timestamp);
        } else {
            jdbc.update("""
                    UPDATE player_items SET quantity = quantity + ?, version = version + 1, updated_at = ?
                    WHERE id = ? AND player_id = ? AND status = 'BAG'
                    """, quantity, timestamp, stacks.getFirst(), playerId);
        }
    }

    private String json(JsonNode value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("无法序列化装备词条", error);
        }
    }
}
