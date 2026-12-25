package com.wangchen.tribulation;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wangchen.battle.PlayerDeathService;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.player.BreakthroughPills;
import com.wangchen.player.PlayerAccess;
import com.wangchen.player.PlayerEntity;
import com.wangchen.chat.SystemMessageService;
import com.wangchen.item.ElixirRecovery;
import com.wangchen.player.PlayerStatCalculator;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Durable, row-locked tribulation state machine. The active session is copied into
 * players.flags, allowing a refresh or a re-login to resume the same lightning wave.
 */
@Service
public class TribulationService {
    private static final String SESSION_FLAG = "activeTribulation";
    private static final String SESSION_ID_FLAG = "activeTribulationId";
    private static final Duration SESSION_TIMEOUT = Duration.ofMinutes(15);
    private static final Set<String> ACTIONS = Set.of("ENDURE", "TALISMAN", "HEAL", "ABORT");
    private static final Set<String> HEAL_ITEMS = Set.of(
            "elixir_hp_small", "elixir_hp_medium", "elixir_hp_large", "elixir_hp_supreme",
            "elixir_mp_small", "elixir_mp_medium", "elixir_mp_large", "elixir_mp_supreme");

    private final SystemMessageService systemMessages;
    private final PlayerAccess access;
    private final PlayerStatCalculator stats;
    private final PlayerDeathService deaths;
    private final JdbcTemplate jdbc;
    private final GameDataRegistry data;
    private final TimeProvider time;
    private final TribulationRoll roll;
    private final ObjectMapper mapper;
    private final TribulationLogRepository logs;

    public TribulationService(PlayerAccess access, PlayerStatCalculator stats, SystemMessageService systemMessages,
                              PlayerDeathService deaths, JdbcTemplate jdbc, GameDataRegistry data,
                              TimeProvider time, TribulationRoll roll, ObjectMapper mapper,
                              TribulationLogRepository logs) {
        this.access = access;
        this.stats = stats;
        this.systemMessages = systemMessages;
        this.deaths = deaths;
        this.jdbc = jdbc;
        this.data = data;
        this.time = time;
        this.roll = roll;
        this.mapper = mapper;
        this.logs = logs;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> current() {
        PlayerEntity player = access.lockCurrent();
        Instant now = time.now();
        ObjectNode session = session(player);
        if (session != null && expired(session, now)) {
            return timeout(player, session, now);
        }
        return snapshot(player, session, data.readView());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void expire(long playerId) {
        PlayerEntity player = access.lockPlayer(playerId);
        ObjectNode active = session(player);
        if (active != null && expired(active, time.now())) timeout(player, active, time.now());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> start(TribulationStartRequest request) {
        int pills = request.pillCount() == null ? 0 : request.pillCount();
        if (pills < 0 || pills > 100) throw new BusinessException(400, "破境丹数量须为 0 至 100");
        if (request.wardPillItemId() != null && request.wardPillItemId() <= 0)
            throw new BusinessException(400, "请提供有效的避雷丹 itemId");
        PlayerEntity player = access.lockCurrent();
        access.requireNoBattle(player);
        GameDataRegistry.ReadView view = data.readView();
        JsonNode current = view.require("realms", player.getRealmCode());
        JsonNode next = nextRealm(player.getRealmOrder(), view);
        JsonNode tribulation = current.path("tribulation");
        if (!tribulation.isObject()) throw new BusinessException(409, "当前境界无需渡雷劫");
        if (next == null) throw new BusinessException(409, "已达当前版本最高境界");
        long requiredExp = current.path("expRequired").asLong();
        long requiredStones = current.path("breakthroughStones").asLong(current.path("thresholdStones").asLong(0));
        if (player.getExp() < requiredExp) throw new BusinessException(409, "修为不足，请先收功修炼");
        if (player.getSpiritStones() < requiredStones) throw new BusinessException(409, "叩关灵石不足");
        String pillCode = BreakthroughPills.code(request.pillCode());

        Instant now = time.now();
        long wardItemId = request.wardPillItemId() == null ? 0L : request.wardPillItemId();
        double wardResistance = wardItemId > 0 ? consumeWard(player, view, wardItemId, now) : 0;
        BreakthroughPills.consume(jdbc, view, player, pillCode, pills, now);
        List<String> consumedPills = java.util.Collections.nCopies(pills, pillCode);
        BigDecimal rate = BreakthroughPills.rate(current, pillCode, pills);
        boolean passed = roll.nextDouble() < rate.doubleValue();

        if (!passed) {
            long loss = failureLoss(current);
            player.setExp(Math.max(0L, player.getExp() - loss));
            player.setSpiritStones(player.getSpiritStones() - requiredStones);
            updatePlayer(player, flags(player), now);
            logs.insert(player.getId(), current.path("code").asText(), next.path("code").asText(),
                    "GATE_FAILED", 0, tribulation.path("totalWaves").asInt(), now);
            audit(player.getId(), "TRIBULATION_GATE", List.of(
                    Map.of("success", false, "expLost", loss, "pillsUsed", consumedPills, "wardPill", wardItemId > 0,
                            "spiritStones", -requiredStones, "successRate", rate)), now);
            return result(player, null, "叩关未成，损失修为 " + loss + "，天劫未被引动。", "GATE_FAILED");
        }

        int totalWaves = positive(tribulation, "totalWaves", 1);
        ObjectNode created = mapper.createObjectNode();
        created.put("id", UUID.randomUUID().toString());
        created.put("fromRealmCode", current.path("code").asText());
        created.put("fromRealmOrder", current.path("order").asInt());
        created.put("toRealmCode", next.path("code").asText());
        created.put("toRealmOrder", next.path("order").asInt());
        created.put("expRequired", requiredExp);
        created.put("failureExpLoss", failureLoss(current));
        created.put("spiritStones", requiredStones);
        created.put("totalWaves", totalWaves);
        created.put("wave", 0);
        created.put("revision", 0);
        created.put("talismanUsed", 0);
        created.put("healUsed", 0);
        double shieldRatio = pills > 0 ? view.require("items", pillCode).path("useEffect").path("shieldMaxHpRatio").asDouble() : 0;
        created.put("shield", (int) Math.round(player.getMaxHp() * shieldRatio));
        created.put("wardResistance", wardResistance);
        created.put("createdAt", now.toString());
        created.put("expiresAt", now.plus(SESSION_TIMEOUT).toString());
        created.put("name", tribulation.path("name").asText("天劫"));
        created.put("baseDamage", tribulation.path("baseDamage").asInt(1));
        created.put("increment", tribulation.path("increment").asDouble(0.15));
        created.put("failureExpLossRatio", current.path("failureExpLossRatio").asDouble(0.10));
        ObjectNode flags = flags(player);
        flags.set(SESSION_FLAG, created);
        flags.put(SESSION_ID_FLAG, created.path("id").asText());
        player.setSpiritStones(player.getSpiritStones() - requiredStones);
        updatePlayer(player, flags, now);
        audit(player.getId(), "TRIBULATION_START", List.of(
                Map.of("fromRealm", current.path("code").asText(), "toRealm", next.path("code").asText(),
                        "pillsUsed", consumedPills, "wardPill", wardItemId > 0,
                        "spiritStones", -requiredStones, "successRate", rate)), now);
        Map<String, Object> response = result(player, created, "叩关成功，天劫已至。", "STARTED");
        response.put("successRate", rate);
        return response;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> action(TribulationActionRequest request) {
        if (request == null || request.actionType() == null) throw new BusinessException(400, "请提交渡劫动作");
        String action = request.actionType().trim().toUpperCase(Locale.ROOT);
        if (!ACTIONS.contains(action)) throw new BusinessException(400, "不支持的渡劫动作");
        PlayerEntity player = access.lockCurrent();
        ObjectNode active = session(player);
        Instant now = time.now();
        if (active == null) throw new BusinessException(409, "当前没有进行中的渡雷劫");
        if (expired(active, now)) return timeout(player, active, now);
        if (request.sessionId() != null && !request.sessionId().equals(active.path("id").asText())
                || request.revision() != null && request.revision() != active.path("revision").asInt())
            throw new BusinessException(409, "天劫回合已变化，请刷新后再应对");
        active.put("revision", active.path("revision").asInt() + 1);
        if ("HEAL".equals(action)) return heal(player, active, request.itemId(), now);
        if ("ABORT".equals(action)) return abort(player, active, now);

        int wave = active.path("wave").asInt();
        int total = active.path("totalWaves").asInt();
        if (wave >= total) throw new BusinessException(409, "该天劫已结算");
        int talismanCount = active.path("talismanUsed").asInt();
        double operationReduction;
        if ("TALISMAN".equals(action)) {
            if (talismanCount >= 3) throw new BusinessException(409, "每场天劫最多使用三张引雷避劫符");
            long id = request.itemId() == null ? findItem(player.getId(), "item_lightning_talisman") : request.itemId();
            consumeExact(player.getId(), id, "item_lightning_talisman", now);
            audit(player.getId(), "TRIBULATION_TALISMAN", List.of(Map.of(
                    "itemId", id, "itemCode", "item_lightning_talisman", "quantity", -1)), now);
            active.put("talismanUsed", talismanCount + 1);
            operationReduction = 0.60;
        } else {
            int cost = Math.max(1, (int) Math.ceil(player.getMaxMp() * 0.10));
            if (player.getMp() >= cost) {
                player.setMp(player.getMp() - cost);
                operationReduction = 0.30;
            } else {
                operationReduction = 0.10;
            }
        }

        int nextWave = wave + 1;
        Damage damage = lightningDamage(player, active, nextWave, operationReduction);
        int hp = Math.max(0, player.getHp() - damage.hpDamage());
        int shield = damage.remainingShield();
        active.put("wave", nextWave);
        active.put("shield", shield);
        player.setHp(hp);
        if (hp <= 0) return settleLethal(player, active, now, nextWave, total);
        if (nextWave >= total) return complete(player, active, now);
        ObjectNode flags = flags(player);
        flags.set(SESSION_FLAG, active);
        flags.put(SESSION_ID_FLAG, active.path("id").asText());
        updatePlayer(player, flags, now);
        Map<String, Object> response = result(player, active,
                "第 " + nextWave + " 道天雷落下，承受 " + damage.rawDamage() + " 点雷伤。", "WAVE");
        response.put("waveDamage", damage.hpDamage());
        response.put("shieldAbsorbed", damage.shieldAbsorbed());
        response.put("operation", action);
        return response;
    }

    private Map<String, Object> heal(PlayerEntity player, ObjectNode active, Long requestedId, Instant now) {
        int used = active.path("healUsed").asInt();
        if (used >= 3) throw new BusinessException(409, "每场天劫最多服用三颗续命丹药");
        long id = requestedId == null ? findFirstHealItem(player) : requestedId;
        Item item = lockItem(player.getId(), id);
        if (!HEAL_ITEMS.contains(item.code())) throw new BusinessException(400, "渡劫中只能服用回血或回灵丹");
        JsonNode config = data.require("items", item.code());
        if (player.getRealmOrder() < config.path("requiredRealmOrder").asInt(1)) throw new BusinessException(409, "境界不足，无法服用此丹");
        int oldHp = player.getHp(), oldMp = player.getMp();
        ElixirRecovery.apply(player, config.path("useEffect"));
        consume(item, now);
        active.put("healUsed", used + 1);
        ObjectNode flags = flags(player);
        flags.set(SESSION_FLAG, active);
        flags.put(SESSION_ID_FLAG, active.path("id").asText());
        updatePlayer(player, flags, now);
        audit(player.getId(), "TRIBULATION_HEAL", List.of(Map.of("itemId", id, "itemCode", item.code(), "quantity", -1)), now);
        String change = player.getHp() > oldHp ? "气血 +" + (player.getHp() - oldHp) : "灵力 +" + (player.getMp() - oldMp);
        return result(player, active, "服下" + config.path("name").asText() + "，" + change + "。本次未推进波次。", "HEAL");
    }

    private Map<String, Object> abort(PlayerEntity player, ObjectNode active, Instant now) {
        long loss = active.path("failureExpLoss").asLong(1);
        player.setExp(Math.max(0L, player.getExp() - loss));
        player.setHp(Math.max(1, (int) Math.ceil(player.getMaxHp() * 0.20)));
        clearSession(player);
        updatePlayer(player, flags(player), now);
        logOutcome(player, active, "ABORTED", active.path("wave").asInt(), now);
        audit(player.getId(), "TRIBULATION_ABORT", List.of(Map.of("expLost", loss)), now);
        return result(player, null, "你散功避劫，保住性命，损失修为 " + loss + "。", "ABORTED");
    }

    private Map<String, Object> settleLethal(PlayerEntity player, ObjectNode active, Instant now,
                                               int wave, int total) {
        int order = active.path("fromRealmOrder").asInt();
        if (order == 4) {
            long loss = (long) Math.ceil(active.path("expRequired").asLong() * 0.15);
            player.setExp(Math.max(0L, player.getExp() - loss));
            player.setHp(Math.max(1, (int) Math.ceil(player.getMaxHp() * 0.20)));
            clearSession(player);
            updatePlayer(player, flags(player), now);
            logOutcome(player, active, "FOUNDATION_DAMAGED", wave - 1, now);
            return result(player, null, "青雷击穿道基，你重伤保命，损失修为 " + loss + "。", "FOUNDATION_DAMAGED");
        }
        long doll = findItemOrZero(player.getId(), "item_substitute_doll");
        if (doll > 0) {
            consumeExact(player.getId(), doll, "item_substitute_doll", now);
            audit(player.getId(), "TRIBULATION_SUBSTITUTE", List.of(Map.of(
                    "itemId", doll, "itemCode", "item_substitute_doll", "quantity", -1)), now);
            long loss = active.path("failureExpLoss").asLong(1);
            player.setExp(Math.max(0L, player.getExp() - loss));
            player.setHp(Math.max(1, (int) Math.ceil(player.getMaxHp() * 0.15)));
            clearSession(player);
            updatePlayer(player, flags(player), now);
            logOutcome(player, active, "SUBSTITUTE_SURVIVED", wave - 1, now);
            return result(player, null, "替劫灵偶替你承受天劫，你保住一线生机。", "SUBSTITUTE_SURVIVED");
        }
        ObjectNode deathState = mapper.createObjectNode().put("status", "DEFEAT").put("outcome", "DEAD")
                .put("battleId", "tribulation-" + active.path("id").asText()).put("revision", active.path("revision").asInt())
                .put("wavesSurvived", wave - 1).put("totalWaves", total).put("tribulationName", active.path("name").asText())
                .put("toRealmCode", active.path("toRealmCode").asText()).put("message", "天劫陨落，身死道消。")
                .putNull("active");
        String realmName = data.require("realms", player.getRealmCode()).path("name").asText();
        boolean deleted = deaths.deleteOnTribulationDeath(player, deathState, realmName);
        logOutcome(player, active, deleted ? "DEAD" : "GM_SAVED", wave - 1, now);
        if (deleted) return mapper.convertValue(deathState, new com.fasterxml.jackson.core.type.TypeReference<>() {});
        player.setHp(Math.max(1, (int) Math.ceil(player.getMaxHp() * 0.15)));
        clearSession(player);
        updatePlayer(player, flags(player), now);
        return result(player, null, "天劫击穿护体，幸得天道留情保住性命。", "GM_SAVED");
    }

    private Map<String, Object> complete(PlayerEntity player, ObjectNode active, Instant now) {
        GameDataRegistry.ReadView view = data.readView();
        JsonNode next = view.require("realms", active.path("toRealmCode").asText());
        player.setExp(Math.max(0L, player.getExp() - active.path("expRequired").asLong()));
        player.setRealmCode(next.path("code").asText());
        player.setRealmOrder(next.path("order").asInt());
        clearSession(player);
        stats.recalculate(player, true, view);
        updatePlayer(player, flags(player), now);
        logOutcome(player, active, "SUCCESS", active.path("totalWaves").asInt(), now);
        audit(player.getId(), "TRIBULATION_SUCCESS", List.of(Map.of(
                "fromRealm", active.path("fromRealmCode").asText(), "toRealm", next.path("code").asText(),
                "waves", active.path("totalWaves").asInt())), now);
        String announcement = "【渡劫功成】" + player.getDaoName() + "渡过" + active.path("name").asText() + "，踏入" + next.path("name").asText() + "！";
        systemMessages.announce(announcement);
        return result(player, null, "天劫功成，已踏入" + next.path("name").asText() + "。", "SUCCESS");
    }

    private Map<String, Object> timeout(PlayerEntity player, ObjectNode active, Instant now) {
        long loss = active.path("failureExpLoss").asLong(1);
        player.setExp(Math.max(0L, player.getExp() - loss));
        player.setHp(Math.max(1, (int) Math.ceil(player.getMaxHp() * 0.20)));
        clearSession(player);
        updatePlayer(player, flags(player), now);
        logOutcome(player, active, "EXPIRED", active.path("wave").asInt(), now);
        return result(player, null, "天劫超时，已自动散功，损失修为 " + loss + "。", "EXPIRED");
    }

    private Damage lightningDamage(PlayerEntity player, ObjectNode active, int wave, double operationReduction) {
        double base = active.path("baseDamage").asDouble(1)
                * (1 + active.path("increment").asDouble(0.15) * (wave - 1));
        double defense = player.getDef() * 0.65;
        double resistance = active.path("wardResistance").asDouble(0)
                + equipmentResistance(player.getId());
        resistance = Math.min(0.75, resistance);
        int raw = Math.max(1, (int) Math.round((base - defense) * (1 - operationReduction)
                * (1 - resistance) * (1 - rootResistance(player.getSpiritRoot())) * (0.93 + roll.nextDouble() * 0.14)));
        int shield = active.path("shield").asInt(0);
        int absorbed = Math.min(shield, raw);
        return new Damage(raw, raw - absorbed, shield - absorbed, absorbed);
    }

    private void consumeExact(long playerId, long itemId, String expectedCode, Instant now) {
        Item item = lockItem(playerId, itemId);
        if (!expectedCode.equals(item.code())) throw new BusinessException(400, "物品不符合当前渡劫用途");
        consume(item, now);
    }

    private double consumeWard(PlayerEntity player, GameDataRegistry.ReadView view, long itemId, Instant now) {
        Item item = lockItem(player.getId(), itemId);
        JsonNode config = view.require("items", item.code());
        if (!config.path("usableInTribulation").asBoolean() || !"THUNDER_WARD".equals(config.at("/useEffect/type").asText()))
            throw new BusinessException(400, "物品不符合当前渡劫用途");
        if (player.getRealmOrder() < config.path("requiredRealmOrder").asInt(1))
            throw new BusinessException(409, "境界不足，无法服用此丹");
        consume(item, now);
        return config.at("/useEffect/value").asDouble();
    }

    private void consume(Item item, Instant now) {
        int changed = item.quantity() == 1
                ? jdbc.update("DELETE FROM player_items WHERE id=? AND player_id=? AND status='BAG' AND quantity=1", item.id(), item.playerId())
                : jdbc.update("UPDATE player_items SET quantity=quantity-1,version=version+1,updated_at=? WHERE id=? AND player_id=? AND status='BAG' AND quantity>1",
                    Timestamp.from(now), item.id(), item.playerId());
        if (changed != 1) throw new BusinessException(409, "物品状态已变化，请刷新储物袋");
    }

    private Item lockItem(long playerId, long itemId) {
        if (itemId <= 0) throw new BusinessException(400, "请提供有效的 itemId");
        List<Item> rows = jdbc.query("SELECT id,item_code,quantity FROM player_items WHERE id=? AND player_id=? AND status='BAG' FOR UPDATE",
                (rs, row) -> new Item(rs.getLong("id"), playerId, rs.getString("item_code"), rs.getInt("quantity")), itemId, playerId);
        if (rows.isEmpty()) throw new BusinessException(404, "物品不存在或不在储物袋");
        return rows.getFirst();
    }

    private long findItem(long playerId, String code) {
        long id = findItemOrZero(playerId, code);
        if (id == 0) throw new BusinessException(409, "缺少渡劫所需物品：" + code);
        return id;
    }

    private long findItemOrZero(long playerId, String code) {
        List<Long> ids = jdbc.query("SELECT id FROM player_items WHERE player_id=? AND item_code=? AND status='BAG' ORDER BY id LIMIT 1",
                (rs, row) -> rs.getLong("id"), playerId, code);
        return ids.isEmpty() ? 0 : ids.getFirst();
    }

    private long findFirstHealItem(PlayerEntity player) {
        var view = data.readView();
        List<Long> ids = jdbc.query("""
                SELECT id,item_code FROM player_items WHERE player_id=? AND category='ELIXIR' AND status='BAG' ORDER BY id
                """, (rs, row) -> {
            String code = rs.getString("item_code");
            if (!HEAL_ITEMS.contains(code)) return null;
            JsonNode config = view.require("items", code);
            if (player.getRealmOrder() < config.path("requiredRealmOrder").asInt(1)) return null;
            boolean hp = "HEAL".equals(config.path("useEffect").path("type").asText());
            boolean needed = hp ? player.getHp() < player.getMaxHp() : player.getMp() < player.getMaxMp();
            return needed ? rs.getLong("id") : null;
        }, player.getId());
        return ids.stream().filter(java.util.Objects::nonNull).findFirst()
                .orElseThrow(() -> new BusinessException(409, "当前没有可生效的回血或回灵丹药"));
    }

    private double rootResistance(String root) {
        return "THUNDER".equals(root) ? 0.15 : 0.0;
    }

    private double equipmentResistance(long playerId) {
        var view = data.readView();
        return jdbc.queryForList("SELECT item_code FROM player_items WHERE player_id=? AND status='EQUIPPED'", String.class, playerId)
                .stream().mapToDouble(code -> view.require("items", code).path("specialEffects").path("tribulationDamageReduction").asDouble()).sum();
    }

    private long failureLoss(JsonNode realm) {
        double ratio = realm.path("failureExpLossRatio").asDouble(0.10);
        return Math.max(1L, BigDecimal.valueOf(realm.path("expRequired").asLong())
                .multiply(BigDecimal.valueOf(ratio)).setScale(0, RoundingMode.CEILING).longValueExact());
    }

    private JsonNode nextRealm(int order, GameDataRegistry.ReadView view) {
        for (JsonNode realm : (JsonNode) view.bundle().get("realms"))
            if (realm.path("order").asInt() == order + 1) return realm;
        return null;
    }

    private Map<String, Object> snapshot(PlayerEntity player, ObjectNode active, GameDataRegistry.ReadView view) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("active", active == null ? null : mapper.convertValue(active, Map.class));
        JsonNode current = view.require("realms", player.getRealmCode());
        JsonNode next = nextRealm(player.getRealmOrder(), view);
        result.put("currentRealm", current);
        result.put("nextRealm", next);
        result.put("ready", access.canStartBreakthrough(player) && next != null && current.has("tribulation")
                && player.getSpiritStones() >= current.path("breakthroughStones").asLong()
                && player.getExp() >= current.path("expRequired").asLong());
        result.put("requiresTribulation", current.has("tribulation"));
        result.put("accountDeleted", false);
        return result;
    }

    private Map<String, Object> result(PlayerEntity player, ObjectNode active, String message, String outcome) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("outcome", outcome);
        result.put("message", message);
        result.put("active", active == null ? null : mapper.convertValue(active, Map.class));
        result.put("hp", player.getHp());
        result.put("maxHp", player.getMaxHp());
        result.put("mp", player.getMp());
        result.put("maxMp", player.getMaxMp());
        result.put("exp", player.getExp());
        result.put("realmCode", player.getRealmCode());
        result.put("realmOrder", player.getRealmOrder());
        result.put("accountDeleted", false);
        return result;
    }

    private ObjectNode session(PlayerEntity player) {
        Object value = player.getFlags() == null ? null : player.getFlags().get(SESSION_FLAG);
        if (value == null) return null;
        return mapper.convertValue(value, ObjectNode.class);
    }

    private ObjectNode flags(PlayerEntity player) {
        if (player.getFlags() == null) return mapper.createObjectNode();
        return mapper.convertValue(player.getFlags(), ObjectNode.class);
    }

    private void clearSession(PlayerEntity player) {
        ObjectNode flags = flags(player);
        flags.remove(SESSION_FLAG);
        flags.remove(SESSION_ID_FLAG);
        player.setFlags(mapper.convertValue(flags, Map.class));
    }

    private void updatePlayer(PlayerEntity player, ObjectNode flags, Instant now) {
        player.setFlags(mapper.convertValue(flags, Map.class));
        jdbc.update("""
                UPDATE players SET exp=?,spirit_stones=?,hp=?,mp=?,realm_code=?,realm_order=?,flags=CAST(? AS jsonb),vitals_updated_at=?,version=version+1
                WHERE id=?
                """, player.getExp(), player.getSpiritStones(), player.getHp(), player.getMp(), player.getRealmCode(),
                player.getRealmOrder(), encode(flags), Timestamp.from(now), player.getId());
    }

    private void logOutcome(PlayerEntity player, ObjectNode active, String outcome, int waves, Instant now) {
        logs.insert(player.getId(), active.path("fromRealmCode").asText(), active.path("toRealmCode").asText(),
                outcome, Math.max(0, waves), active.path("totalWaves").asInt(1), now);
    }

    private void audit(long playerId, String source, Object details, Instant now) {
        long delta = 0;
        JsonNode entries = mapper.valueToTree(details);
        for (JsonNode entry : entries) delta += entry.path("spiritStones").asLong(0);
        jdbc.update("""
                INSERT INTO economy_logs(player_id,source_type,delta_stones,item_changes,created_at)
                VALUES(?,?,?,CAST(? AS jsonb),?)
                """, playerId, source, delta, encode(details), Timestamp.from(now));
    }

    private boolean expired(ObjectNode session, Instant now) {
        try { return !now.isBefore(Instant.parse(session.path("expiresAt").asText())); }
        catch (RuntimeException ignored) { return true; }
    }

    private static int positive(JsonNode object, String field, int fallback) {
        int value = object.path(field).asInt(fallback);
        return value > 0 ? value : fallback;
    }

    private String encode(Object value) {
        try { return mapper.writeValueAsString(value); }
        catch (JsonProcessingException error) { throw new IllegalStateException("无法序列化渡劫状态", error); }
    }

    private record Item(long id, long playerId, String code, int quantity) { }
    private record Damage(int rawDamage, int hpDamage, int remainingShield, int shieldAbsorbed) { }
}
