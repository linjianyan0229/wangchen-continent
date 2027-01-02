package com.wangchen.explore;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.item.ItemGrantService;
import com.wangchen.idle.StaminaRecovery;
import com.wangchen.idle.StaminaSettings;
import com.wangchen.battle.BattleRoomManager;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongUnaryOperator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Exploration mutations share the player row lock with battle creation and settlement. */
@Service
public class ExploreService {
    private static final Set<String> AVAILABLE_TYPES = Set.of("GATHER", "LORE", "CHOICE");
    private static final Set<String> ITEM_CATEGORIES = Set.of("ELIXIR", "EQUIP", "MATERIAL", "TOKEN");
    private final JdbcTemplate jdbc;
    private final GameDataRegistry gameData;
    private final TimeProvider time;
    private final ObjectMapper mapper;
    private final ItemGrantService itemGrants;
    private final StaminaSettings staminaSettings;
    private BattleRoomManager battles;
    @Autowired(required = false) private com.wangchen.chat.SystemMessageService messages;
    @Value("${wangchen.battle.enabled:false}") private boolean combatEnabled;

    public ExploreService(JdbcTemplate jdbc, GameDataRegistry gameData, TimeProvider time, ObjectMapper mapper) {
        this(jdbc, gameData, time, mapper, new ItemGrantService(jdbc, gameData, mapper));
    }

    public ExploreService(JdbcTemplate jdbc, GameDataRegistry gameData, TimeProvider time, ObjectMapper mapper,
                          ItemGrantService itemGrants) {
        this(jdbc, gameData, time, mapper, itemGrants, null);
    }

    public ExploreService(JdbcTemplate jdbc, GameDataRegistry gameData, TimeProvider time, ObjectMapper mapper,
                          ItemGrantService itemGrants, BattleRoomManager battles) {
        this(jdbc, gameData, time, mapper, itemGrants, battles,
                new StaminaSettings(StaminaRecovery.SECONDS_PER_POINT));
    }

    @Autowired
    public ExploreService(JdbcTemplate jdbc, GameDataRegistry gameData, TimeProvider time, ObjectMapper mapper,
                          ItemGrantService itemGrants, BattleRoomManager battles, StaminaSettings staminaSettings) {
        this.jdbc = jdbc;
        this.gameData = gameData;
        this.time = time;
        this.mapper = mapper;
        this.itemGrants = itemGrants;
        this.battles = battles;
        this.staminaSettings = staminaSettings;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> switchRegion(String code) {
        Player player = player(true);
        requireNoBattle(player);
        if (pending(progress(player.id())) != null) throw new BusinessException(409, "请先完成当前奇遇");
        JsonNode region = findRegion(table(gameData.bundle(), "regions"), code);
        Progress state = progress(player.id()).stream().filter(p -> p.regionCode().equals(code)).findFirst().orElse(null);
        String reason = lockReason(player, region, state);
        if (reason != null) throw new BusinessException(403, reason);
        if ("SECRET_REALM".equals(region.path("type").asText())) throw new BusinessException(403, "请从秘境组队开启远征");
        jdbc.update("UPDATE players SET flags=jsonb_set(flags,'{exploreRegionCode}',to_jsonb(?::text)),version=version+1 WHERE id=?", code, player.id());
        return regions();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String, Object> regions() {
        Player player = player(false);
        List<Progress> progress = progress(player.id());
        JsonNode regions = table(gameData.bundle(), "regions");
        List<JsonNode> result = new ArrayList<>();
        for (JsonNode config : regions) {
            ObjectNode region = config.deepCopy();
            Progress state = progress.stream()
                    .filter(row -> row.regionCode().equals(config.path("code").asText())).findFirst().orElse(null);
            String reason = lockReason(player, config, state);
            region.put("unlocked", reason == null);
            region.put("reason", reason);
            region.put("current", player.regionCode().equals(config.path("code").asText()));
            region.put("exploreCount", state == null ? 0 : state.exploreCount());
            region.set("pendingEvent", state == null ? null : state.pendingEvent());
            result.add(region);
        }
        Map<String, Object> response = state(player, time.now(), pending(progress));
        response.put("regions", result);
        return response;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> step(String requestedRegionCode) {
        Player player = player(true);
        requireNoBattle(player);
        List<Progress> progress = progress(player.id());
        Instant now = time.now();
        com.wangchen.player.Vitals.settle(jdbc, player.id(), now);
        Progress pending = pending(progress);
        if (pending != null) {
            // Resume the stored event without spending stamina or rerolling its rewards.
            Map<String, Object> response = state(player, now, pending);
            response.put("type", "CHOICE");
            response.put("event", pending.pendingEvent());
            response.put("exploreCount", pending.exploreCount());
            return response;
        }
        if (requestedRegionCode != null && !requestedRegionCode.equals(player.regionCode())) {
            throw new BusinessException(409, "当前地区已变化，请刷新地区列表后再探索");
        }
        Map<String, Object> bundle = gameData.bundle();
        JsonNode region = findRegion(table(bundle, "regions"), player.regionCode());
        Progress regionProgress = progress.stream()
                .filter(row -> row.regionCode().equals(player.regionCode())).findFirst().orElse(null);
        String reason = lockReason(player, region, regionProgress);
        if (reason != null) throw new BusinessException(403, reason);
        if ("SECRET_REALM".equals(region.path("type").asText())) throw new BusinessException(403, "请从秘境组队开启远征");

        // Select before any mutation so a combat-only/empty pool never charges stamina.
        JsonNode event = selectEvent(table(bundle, "events"), player.regionCode(), player.realmOrder(),
                bound -> ThreadLocalRandom.current().nextLong(bound), combatEnabled && battles != null,
                player.flags().path("storyFlags"));
        ExploreStamina stamina = stamina(player, now);
        int cost = region.path("exploreStaminaCost").asInt();
        if (cost <= 0) throw new IllegalStateException("探索精力消耗配置无效");
        if (stamina.value() < cost) throw new BusinessException(409, "精力不足，请稍候恢复");
        String type = event.path("type").asText();
        Rewards rewards = Set.of("CHOICE", "COMBAT").contains(type) ? null : rewards(event.path("rewards"));
        ObjectNode pendingEvent = null;
        if ("CHOICE".equals(type)) {
            pendingEvent = event.deepCopy();
            pendingEvent.put("eventCode", event.path("code").asText());
        }
        jdbc.update("""
                UPDATE players SET stamina = ?, stamina_updated_at = ?, version = version + 1
                WHERE id = ?
                """, stamina.value() - cost, Timestamp.from(stamina.updatedAt()), player.id());
        jdbc.update("""
                INSERT INTO player_region_progress
                    (player_id, region_code, explore_count, pending_event, updated_at)
                VALUES (?, ?, 1, CAST(? AS jsonb), ?)
                ON CONFLICT (player_id, region_code) DO UPDATE
                SET explore_count = player_region_progress.explore_count + 1,
                    pending_event = EXCLUDED.pending_event, updated_at = EXCLUDED.updated_at
                """, player.id(), player.regionCode(), pendingEvent == null ? null : json(pendingEvent),
                Timestamp.from(now));
        Player updated = player.withStamina(stamina.value() - cost, stamina.updatedAt());
        if (rewards != null) {
            updated = grant(updated, rewards, now);
            completeEncounter(player, event);
        }
        int count = regionProgress == null ? 1 : Math.incrementExact(regionProgress.exploreCount());
        Progress newPending = pendingEvent == null ? null
                : new Progress(player.regionCode(), false, count, pendingEvent);
        Map<String, Object> response = state(updated, now, newPending);
        response.put("type", type);
        response.put("event", pendingEvent == null ? event : pendingEvent);
        response.put("rewards", rewards == null ? null : rewards.payload());
        response.put("exploreCount", count);
        if ("COMBAT".equals(type)) {
            Map<String, Object> battle = battles.start(player.id(), player.regionCode(), event.path("monsterCode").asText(), bundle);
            response.put("battleId", battle.get("battleId")); response.put("battleState", battle);
        }
        return response;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> choice(String eventCode, String choiceCode) {
        if (eventCode == null || eventCode.isBlank() || choiceCode == null || choiceCode.isBlank()) {
            throw new BusinessException(400, "请提供 eventCode 和 choiceCode");
        }
        Player player = player(true);
        requireNoBattle(player);
        Progress pending = pending(progress(player.id()));
        if (pending == null) throw new BusinessException(409, "没有待处理的奇遇，或该奇遇已完成");
        JsonNode event = pending.pendingEvent();
        if (!"CHOICE".equals(event.path("type").asText())
                || !eventCode.equals(event.path("eventCode").asText())) {
            throw new BusinessException(409, "奇遇已变化，请重新读取待处理奇遇");
        }
        JsonNode selected = null;
        for (JsonNode option : event.path("choices")) {
            if (choiceCode.equals(option.path("code").asText())) {
                selected = option;
                break;
            }
        }
        if (selected == null) throw new BusinessException(400, "该奇遇不存在此选项");
        long costStones = amount(selected.path("costStones"));
        if (costStones > player.stones()) throw new BusinessException(409, "灵石不足，无法完成此项抉择");
        // Rewards come from the persisted snapshot, even after a configuration reload.
        Rewards rewards = rewards(selected.path("rewards"));
        Instant now = time.now();
        int changed = jdbc.update("""
                UPDATE player_region_progress SET pending_event = NULL, updated_at = ?
                WHERE player_id = ? AND region_code = ? AND pending_event IS NOT NULL
                """, Timestamp.from(now), player.id(), pending.regionCode());
        if (changed != 1) throw new BusinessException(409, "该奇遇已完成，请勿重复提交");
        Player updated = grant(player, rewards, now, costStones);
        completeEncounter(player, event);
        Map<String, Object> response = state(updated, now, null);
        response.put("type", "CHOICE");
        response.put("eventCode", eventCode);
        response.put("choiceCode", choiceCode);
        response.put("event", event);
        response.put("choice", selected);
        if (selected.has("outcomeText")) response.put("outcomeText", selected.path("outcomeText").asText());
        response.put("rewards", rewards.payload());
        response.put("exploreCount", pending.exploreCount());
        return response;
    }

    private Player player(boolean lock) {
        long userId = StpUtil.getLoginIdAsLong();
        List<Integer> statuses = jdbc.query("SELECT status FROM users WHERE id = ?",
                (rs, row) -> rs.getInt("status"), userId);
        if (statuses.isEmpty()) throw new BusinessException(401, "账号不存在，请重新登录");
        if (statuses.getFirst() != 1) throw new BusinessException(403, "账号已停用");
        List<Long> ids = jdbc.query("SELECT id FROM players WHERE user_id = ?",
                (rs, row) -> rs.getLong("id"), userId);
        if (ids.isEmpty()) throw new BusinessException(404, "尚未创建角色");
        // All mutations serialize on the player ID, shared with other gameplay modules.
        List<Player> players = jdbc.query("""
                SELECT id, realm_order, idle_region_code, exp, spirit_stones, stamina, max_stamina,
                    stamina_updated_at, flags FROM players WHERE id = ? AND user_id = ?
                """ + (lock ? " FOR UPDATE" : ""), (rs, row) -> new Player(rs.getLong("id"),
                rs.getInt("realm_order"), exploreRegion(rs.getString("idle_region_code"), readJson(rs.getString("flags"))), rs.getLong("exp"),
                rs.getLong("spirit_stones"), rs.getInt("stamina"), rs.getInt("max_stamina"),
                rs.getTimestamp("stamina_updated_at").toInstant(), readJson(rs.getString("flags"))),
                ids.getFirst(), userId);
        if (players.isEmpty()) throw new BusinessException(404, "尚未创建角色");
        return players.getFirst();
    }

    private List<Progress> progress(long playerId) {
        return jdbc.query("""
                SELECT region_code, secret_unlocked, explore_count, pending_event
                FROM player_region_progress WHERE player_id = ? ORDER BY id
                """, (rs, row) -> new Progress(rs.getString("region_code"), rs.getBoolean("secret_unlocked"),
                rs.getInt("explore_count"), readJson(rs.getString("pending_event"))), playerId);
    }

    private static Progress pending(List<Progress> progress) {
        return progress.stream().filter(row -> row.pendingEvent() != null).findFirst().orElse(null);
    }

    private String lockReason(Player player, JsonNode region, Progress progress) {
        int required = region.path("requiredRealmOrder").asInt(Integer.MAX_VALUE);
        if (player.realmOrder() < required) {
            String realmName = "境界等级 " + required;
            for (JsonNode realm : table(gameData.bundle(), "realms")) {
                if (realm.path("order").asInt() == required) realmName = realm.path("name").asText();
            }
            return "需达到【" + realmName + "】解锁";
        }
        if ("SECRET_REALM".equals(region.path("type").asText())
                && (progress == null || !progress.secretUnlocked())) {
            return "需组队解锁（至少 " + region.path("teamUnlockRule").path("minTeamSize").asInt(2)
                    + " 人，每次需钥匙）";
        }
        return null;
    }

    static JsonNode selectEvent(JsonNode events, String regionCode, int realmOrder, LongUnaryOperator random) {
        return selectEvent(events, regionCode, realmOrder, random, false);
    }

    static JsonNode selectEvent(JsonNode events, String regionCode, int realmOrder, LongUnaryOperator random, boolean combatEnabled) {
        return selectEvent(events, regionCode, realmOrder, random, combatEnabled,
                com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode());
    }

    static JsonNode selectEvent(JsonNode events, String regionCode, int realmOrder, LongUnaryOperator random,
                                boolean combatEnabled, JsonNode storyFlags) {
        List<JsonNode> eligible = new ArrayList<>();
        long total = 0;
        for (JsonNode event : events) {
            if (!regionCode.equals(event.path("regionCode").asText())
                    || event.path("minRealmOrder").asInt(1) > realmOrder
                    || !(AVAILABLE_TYPES.contains(event.path("type").asText())
                        || (combatEnabled && "COMBAT".equals(event.path("type").asText())))) continue;
            String requiredFlag = event.path("requiredStoryFlag").asText();
            if (!requiredFlag.isBlank() && !hasStoryFlag(storyFlags, requiredFlag)) continue;
            if (event.path("onceOnly").asBoolean(false)) {
                String completedFlag = event.path("setsStoryFlag").asText(event.path("code").asText());
                if (completedFlag.isBlank()) completedFlag = event.path("code").asText();
                if (hasStoryFlag(storyFlags, completedFlag)) continue;
            }
            long weight = event.path("weight").asLong();
            if (weight <= 0) continue;
            total = Math.addExact(total, weight);
            eligible.add(event);
        }
        if (eligible.isEmpty()) {
            throw new BusinessException(409, "当前地区暂无可用探索事件；未消耗精力");
        }
        long ticket = random.applyAsLong(total);
        if (ticket < 0 || ticket >= total) throw new IllegalStateException("无效的探索随机数");
        for (JsonNode event : eligible) {
            ticket -= event.path("weight").asLong();
            if (ticket >= 0) continue;
            // Split this event's existing tickets evenly once both enemies are eligible.
            JsonNode alternate = event.path("alternateMonster");
            if (alternate.isObject() && realmOrder >= alternate.path("minRealmOrder").asInt() && ticket % 2 == 0) {
                ObjectNode encounter = event.deepCopy();
                encounter.put("monsterCode", alternate.path("monsterCode").asText());
                encounter.put("text", alternate.path("text").asText());
                return encounter;
            }
            return event;
        }
        throw new IllegalStateException("无法选择探索事件");
    }

    // The player's row is locked. Only merge the codex keys, leaving other gameplay flags intact.
    private void completeEncounter(Player player, JsonNode event) {
        String npc = event.path("npcCode").asText("");
        String flag = event.path("setsStoryFlag").asText("");
        if (flag.isBlank() && event.path("onceOnly").asBoolean()) flag = event.path("code").asText();
        if (npc.isBlank() && flag.isBlank()) return;
        ObjectNode patch = mapper.createObjectNode();
        if (!npc.isBlank()) {
            JsonNode old = player.flags().path("metNpcs");
            ObjectNode counts = patch.putObject("metNpcs");
            if (old.isObject()) counts.setAll((ObjectNode) old);
            counts.put(npc, Math.incrementExact(old.path(npc).asInt()));
        }
        if (!flag.isBlank()) {
            JsonNode old = player.flags().path("storyFlags");
            ObjectNode flags = patch.putObject("storyFlags");
            if (old.isObject()) flags.setAll((ObjectNode) old);
            if (old.isArray()) old.forEach(key -> flags.put(key.asText(), true));
            flags.put(flag, true);
        }
        jdbc.update("UPDATE players SET flags=flags || CAST(? AS jsonb), version=version+1 WHERE id=?",
                json(patch), player.id());
    }

    private static boolean hasStoryFlag(JsonNode flags, String code) {
        if (flags == null || flags.isMissingNode() || flags.isNull() || code == null || code.isBlank()) return false;
        if (flags.isArray()) {
            for (JsonNode flag : flags) if (code.equals(flag.asText())) return true;
            return false;
        }
        JsonNode value = flags.path(code);
        return value.asBoolean(false) || "true".equalsIgnoreCase(value.asText());
    }

    private Rewards rewards(JsonNode config) {
        if (config.isMissingNode() || config.isNull()) return new Rewards(0, 0, List.of());
        long exp = amount(config.path("exp"));
        long stones = amount(config.path("spiritStones"));
        Map<String, RewardItem> items = new LinkedHashMap<>();
        for (JsonNode row : config.path("items")) {
            String code = row.path("itemCode").asText();
            String category = gameData.require("items", code).path("category").asText();
            if (!ITEM_CATEGORIES.contains(category)) throw new IllegalStateException("无效的奖励物品分类");
            if (row.has("chance") && ThreadLocalRandom.current().nextDouble() >= row.path("chance").asDouble()) continue;
            int quantity = Math.toIntExact(amount(row.path("quantity")));
            if (row.has("maxQuantity")) quantity = (int) ThreadLocalRandom.current().nextLong(quantity, row.path("maxQuantity").asLong() + 1);
            if (quantity <= 0) throw new IllegalStateException("无效的奖励物品数量");
            RewardItem previous = items.get(code);
            items.put(code, new RewardItem(code, category, previous == null ? quantity
                    : Math.addExact(previous.quantity(), quantity), row.path("broadcast").asBoolean()
                    || previous != null && previous.broadcast()));
        }
        return new Rewards(exp, stones, List.copyOf(items.values()));
    }

    private Player grant(Player player, Rewards rewards, Instant now) {
        return grant(player, rewards, now, 0);
    }

    private Player grant(Player player, Rewards rewards, Instant now, long costStones) {
        if (costStones < 0 || costStones > player.stones()) throw new BusinessException(409, "灵石不足，无法完成此项抉择");
        long exp = Math.addExact(player.exp(), rewards.exp());
        long stones = Math.addExact(player.stones() - costStones, rewards.stones());
        jdbc.update("""
                UPDATE players SET exp = ?, spirit_stones = ?, version = version + 1 WHERE id = ?
                """, exp, stones, player.id());
        for (RewardItem item : rewards.items()) {
            itemGrants.grant(player.id(), item.code(), item.quantity(), now);
            if (item.broadcast() && messages != null) {
                String name = jdbc.queryForObject("SELECT dao_name FROM players WHERE id=?", String.class, player.id());
                messages.announce("【奇遇得宝】道友【" + name + "】历练时寻得【"
                        + gameData.require("items", item.code()).path("name").asText() + "】！");
            }
        }
        jdbc.update("""
                INSERT INTO economy_logs (player_id, source_type, delta_stones, item_changes, created_at)
                VALUES (?, 'EXPLORE', ?, CAST(? AS jsonb), ?)
                """, player.id(), rewards.stones() - costStones, json(rewards.itemChanges()), Timestamp.from(now));
        return new Player(player.id(), player.realmOrder(), player.regionCode(), exp, stones, player.stamina(),
                player.maxStamina(), player.staminaUpdatedAt(), player.flags());
    }

    private Map<String, Object> state(Player player, Instant now, Progress pending) {
        ExploreStamina stamina = stamina(player, now);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("playerId", player.id());
        response.put("currentRegionCode", player.regionCode());
        response.put("realmOrder", player.realmOrder());
        response.put("exp", player.exp());
        response.put("spiritStones", player.stones());
        response.put("stamina", stamina.value());
        response.put("maxStamina", stamina.maximum());
        response.put("staminaUpdatedAt", stamina.updatedAt());
        response.put("nextStaminaRecoveryAt", stamina.nextRecoveryAt());
        response.put("staminaRecoverySeconds", staminaSettings.recoverySeconds());
        response.put("pendingEvent", pending == null ? null : pending.pendingEvent());
        response.put("battleAvailable", combatEnabled && battles != null);
        return response;
    }

    private ExploreStamina stamina(Player player, Instant now) {
        return ExploreStamina.recover(player.stamina(), player.maxStamina(), player.staminaUpdatedAt(), now,
                staminaSettings.recoverySeconds());
    }

    private static void requireNoBattle(Player player) {
        if (player.flags().hasNonNull("activeTribulationId")) throw new BusinessException(409, "渡雷劫进行中，暂时无法探索或处理奇遇");
        if (player.flags().hasNonNull("activeRaidId")) throw new BusinessException(409, "正在秘境远征中");
        JsonNode battleId = player.flags().path("activeBattleId");
        if (!battleId.isMissingNode() && !battleId.isNull() && !battleId.asText().isBlank()) {
            throw new BusinessException(409, "正在战斗中，暂时无法探索或处理奇遇");
        }
    }

    private static String exploreRegion(String idle, JsonNode flags) {
        String code = flags.path("exploreRegionCode").asText(); return code.isBlank() ? idle : code;
    }

    private static JsonNode findRegion(JsonNode regions, String code) {
        for (JsonNode region : regions) if (code.equals(region.path("code").asText())) return region;
        throw new BusinessException(400, "当前地区配置不存在，请联系管理员");
    }

    private static JsonNode table(Map<String, Object> bundle, String name) {
        if (bundle.get(name) instanceof JsonNode array && array.isArray()) return array;
        throw new IllegalStateException("缺少游戏配置：" + name);
    }

    private static long amount(JsonNode value) {
        if (value.isMissingNode()) return 0;
        if (!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() < 0) {
            throw new IllegalStateException("奖励必须为非负整数");
        }
        return value.longValue();
    }

    private JsonNode readJson(String value) {
        if (value == null) return null;
        try {
            return mapper.readTree(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("探索存档 JSON 无效", error);
        }
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("无法保存探索数据", error);
        }
    }

    private record Player(long id, int realmOrder, String regionCode, long exp, long stones, int stamina,
                          int maxStamina, Instant staminaUpdatedAt, JsonNode flags) {
        Player withStamina(int value, Instant timestamp) {
            return new Player(id, realmOrder, regionCode, exp, stones, value, maxStamina, timestamp, flags);
        }
    }

    private record Progress(String regionCode, boolean secretUnlocked, int exploreCount, JsonNode pendingEvent) { }

    private record RewardItem(String code, String category, int quantity, boolean broadcast) { }

    private record Rewards(long exp, long stones, List<RewardItem> items) {
        List<Map<String, Object>> itemChanges() {
            return items.stream().map(item -> Map.<String, Object>of(
                    "itemCode", item.code(), "quantity", item.quantity())).toList();
        }

        Map<String, Object> payload() {
            return Map.of("exp", exp, "spiritStones", stones, "items", itemChanges());
        }
    }
}
