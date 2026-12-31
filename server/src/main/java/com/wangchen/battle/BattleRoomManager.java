package com.wangchen.battle;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wangchen.battle.ws.BattleActionHandler;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.chat.SystemMessageService;
import org.springframework.beans.factory.annotation.Autowired;
import com.wangchen.item.ItemGrantService;
import com.wangchen.item.ItemService;
import com.wangchen.player.PlayerAccess;
import com.wangchen.player.PlayerEntity;
import com.wangchen.player.PlayerStatCalculator;
import com.wangchen.item.EquipmentEffects;
import com.wangchen.skill.CultivationLevel;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class BattleRoomManager implements BattleActionHandler {
    private static final Logger log = LoggerFactory.getLogger(BattleRoomManager.class);
    private final ConcurrentHashMap<String, BattleSession> sessions = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, String> playerBattleIndex = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, String> latestResult = new ConcurrentHashMap<>();
    private final java.util.Set<String> pendingCreation = ConcurrentHashMap.newKeySet();
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final PlayerAccess access;
    private final PlayerStatCalculator stats;
    private final ItemService items;
    private final ItemGrantService grants;
    private final BattleRoll roll;
    private final BattleEngine engine;
    private final TimeProvider time;
    private final TransactionTemplate transactions;
    private SystemMessageService systemMessages;
    private PlayerDeathService deaths;
    private final ConcurrentHashMap<Long, Long> deadUsers = new ConcurrentHashMap<>();

    @Autowired
    public void setDeaths(PlayerDeathService deaths) { this.deaths = deaths; }

    @Autowired(required = false)
    public void setSystemMessages(SystemMessageService systemMessages) { this.systemMessages = systemMessages; }
    @Value("${wangchen.battle.flee-chance:0.65}") private double fleeChance = .65;

    public BattleRoomManager(JdbcTemplate jdbc, ObjectMapper mapper, PlayerAccess access,
                             ItemService items, ItemGrantService grants, BattleRoll roll,
                             TimeProvider time, PlatformTransactionManager transactionManager,
                             PlayerStatCalculator stats) {
        this.stats = stats;
        this.jdbc = jdbc; this.mapper = mapper; this.access = access; this.items = items;
        this.grants = grants; this.roll = roll; this.engine = new BattleEngine(roll); this.time = time;
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** Exploration owns the outer player transaction. Never publish a room for rolled-back encounters. */
    public Map<String, Object> start(long playerId, String regionCode, String monsterCode, Map<String, Object> bundle) {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Battle creation must share the exploration transaction");
        PlayerEntity player = access.lockPlayer(playerId);
        access.requireNoBattle(player);
        com.wangchen.player.Vitals.settle(jdbc, playerId, time.now());
        player = access.lockPlayer(playerId);
        if (playerBattleIndex.containsKey(playerId)) throw new BusinessException(409, "正在战斗中");
        JsonNode monster = require(bundle, "monsters", monsterCode);
        boolean regionMatches = false;
        for (JsonNode region : monster.path("regionCodes")) if (regionCode.equals(region.asText())) regionMatches = true;
        if (!regionMatches || player.getRealmOrder() < monster.path("minRealmOrder").asInt(1))
            throw new BusinessException(403, "当前地区或境界不能挑战此妖兽");
        if (player.getHp() <= 0) throw new BusinessException(409, "气血不足，请先疗伤");
        String id = UUID.randomUUID().toString();
        ObjectNode state = initialState(id, player, regionCode, monster, bundle);
        Map<String, Object> pinned = new java.util.LinkedHashMap<>();
        bundle.forEach((key, value) -> pinned.put(key, value instanceof JsonNode node ? node.deepCopy() : value));
        BattleSession session = new BattleSession(playerId, Map.copyOf(pinned), monster.deepCopy(), state);
        session.userId = player.getUserId();
        session.lastActivity = time.now();
        jdbc.update("UPDATE players SET flags=jsonb_set(flags,'{activeBattleId}',to_jsonb(?::text)),version=version+1 WHERE id=?", id, playerId);
        pendingCreation.add(id);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() {
                sessions.put(id, session); playerBattleIndex.put(playerId, id);
                String previous = latestResult.remove(playerId); if (previous != null) sessions.remove(previous);
            }
            @Override public void afterCompletion(int status) { pendingCreation.remove(id); }
        });
        return session.snapshot(mapper);
    }

    @Override
    public Object action(long playerId, JsonNode payload) {
        if (payload == null || !payload.isObject()) throw new BusinessException(400, "请提供战斗指令");
        BattleSession session = sessions.get(payload.path("battleId").asText());
        if (session == null || session.playerId != playerId) throw new BusinessException(404, "战斗不存在或不属于当前角色");
        session.lock.lock();
        try {
            if (!payload.path("expectedRevision").isIntegralNumber()
                    || !payload.path("expectedRevision").canConvertToLong()
                    || payload.path("expectedRevision").asLong(-1) != session.state.path("revision").asLong())
                throw new BusinessException(409, "战局已更新，请同步战况后重试");
            if (!"ACTIVE".equals(session.state.path("status").asText())) throw new BusinessException(409, "此战已经结束");
            if (session.lastActivity.plusSeconds(900).isBefore(time.now())) {
                expireLocked(session); throw new BusinessException(409, "战局已超时，请重新探索");
            }
            engine.validate(session.state, payload);
            ObjectNode candidate = session.state.deepCopy();
            transactions.executeWithoutResult(tx -> {
                PlayerEntity player = access.lockPlayer(playerId);
                assertActive(player, session);
                if ("USE_ITEM".equals(payload.path("actionType").asText())) {
                    String code = items.consumeItem(playerId, payload.path("itemId").asLong(), 1, "BATTLE_POTION");
                    if (!code.equals(BattleEngine.item(candidate, payload.path("itemId").asLong()).path("itemCode").asText()))
                        throw new BusinessException(409, "丹药已变化");
                }
                engine.advance(candidate, payload, session.monster, fleeChance);
                persist(player, session, candidate);
            });
            publish(session, candidate);
            if (candidate.path("accountDeleted").asBoolean()) deadUsers.put(playerId, session.userId);
            return session.snapshot(mapper);
        } finally { session.lock.unlock(); }
    }

    @Override
    public Object current(long playerId) {
        String id = playerBattleIndex.getOrDefault(playerId, latestResult.get(playerId));
        BattleSession session = id == null ? null : sessions.get(id);
        if (session == null) {
            // HP/MP and potion use are persisted per action; after a process restart release orphan flags.
            transactions.executeWithoutResult(tx -> {
                PlayerEntity player = access.lockPlayer(playerId);
                Object flag = player.getFlags().get("activeBattleId");
                if (flag != null && !pendingCreation.contains(flag.toString()) && !sessions.containsKey(flag.toString())) clearFlag(playerId, flag.toString());
            });
            return null;
        }
        session.lock.lock();
        try {
            if ("ACTIVE".equals(session.state.path("status").asText())
                    && session.lastActivity.plusSeconds(900).isBefore(time.now())) expireLocked(session);
            return session.snapshot(mapper);
        } finally { session.lock.unlock(); }
    }

    private void assertActive(PlayerEntity player, BattleSession session) {
        if (!session.state.path("battleId").asText().equals(player.getFlags().get("activeBattleId")))
            throw new BusinessException(409, "当前战局已结束或发生变化");
        Integer status = jdbc.queryForObject("SELECT status FROM users WHERE id=?", Integer.class, player.getUserId());
        if (status == null || status != 1) throw new BusinessException(403, "账号已停用");
    }

    private void persist(PlayerEntity player, BattleSession session, ObjectNode state) {
        ObjectNode p = BattleEngine.unit(state, "player");
        if ("DEFEAT".equals(state.path("status").asText())) {
            if (deaths == null) throw new IllegalStateException("Player death service is required");
            if (deaths.deleteOnDeath(player, session, state)) return;
            if (!state.path("substituteSaved").asBoolean()) {
                p.put("hp", Math.max(1, p.path("maxHp").asInt() / 10));
                BattleEngine.log(state, "GM 保护生效，账号保留，气血恢复至一成。");
            }
        }
        long exp = player.getExp(), stones = player.getSpiritStones();
        if ("VICTORY".equals(state.path("status").asText())) {
            JsonNode rewards = session.monster.path("rewards");
            long expGain = range(rewards.path("expRange")), stoneGain = range(rewards.path("spiritStonesRange"));
            exp = Math.addExact(exp, expGain); stones = Math.addExact(stones, stoneGain);
            List<Map<String, Object>> loot = new ArrayList<>();
            for (JsonNode drop : session.monster.path("drops")) if (roll.random() < drop.path("chance").asDouble()) {
                String code = drop.path("itemCode").asText(); int quantity = Math.toIntExact(range(drop.path("quantityRange")));
                JsonNode item = require(session.bundle, "items", code);
                grants.grant(player.getId(), code, quantity, time.now(), item);
                loot.add(Map.of("itemCode", code, "quantity", quantity,
                        "name", item.path("name").asText(code), "icon", item.path("icon").asText()));
                if (drop.path("broadcast").asBoolean() && systemMessages != null)
                    systemMessages.announce(player.getDaoName() + "击败【" + session.monster.path("name").asText()
                            + "】，获得稀有掉落【" + item.path("name").asText(code) + "】×" + quantity + "！");
            }
            ArrayNode proficiencyChanges = mapper.createArrayNode();
            for (JsonNode skill : state.withArray("skills")) if (skill.path("casts").asInt() > 0)
                grantProficiency(session, skill.path("code").asText(), skill.path("casts").asInt(), proficiencyChanges, (ObjectNode) skill);
            for (String code : jdbc.queryForList("SELECT skill_code FROM player_skills WHERE player_id=? AND is_main_cultivation=true", String.class, player.getId()))
                if (grantProficiency(session, code, 1, proficiencyChanges, null)) {
                    player.setHp(p.path("hp").asInt());
                    player.setMp(p.path("mp").asInt());
                    var updated = stats.recalculate(player, false);
                    p.put("hp", player.getHp()).put("mp", player.getMp())
                            .put("maxHp", updated.maxHp()).put("maxMp", updated.maxMp())
                            .put("atk", updated.atk()).put("def", updated.def()).put("spd", updated.spd());
                }
            ObjectNode result = state.putObject("rewards").put("exp", expGain).put("spiritStones", stoneGain);
            result.set("items", mapper.valueToTree(loot));
            result.set("skillProficiency", proficiencyChanges);
            jdbc.update("INSERT INTO economy_logs(player_id,source_type,delta_stones,item_changes,created_at) VALUES(?,'BATTLE_LOOT',?,CAST(? AS jsonb),?)",
                    player.getId(), stoneGain, json(loot), Timestamp.from(time.now()));
        }
        jdbc.update("UPDATE players SET hp=?,mp=?,exp=?,spirit_stones=?,version=version+1 WHERE id=?",
                p.path("hp").asInt(), p.path("mp").asInt(), exp, stones, player.getId());
        if (!"ACTIVE".equals(state.path("status").asText())) clearFlag(player.getId(), state.path("battleId").asText());
    }

    private record SkillProgress(int level, int proficiency) {}

    static int combatLevel(int proficiency) {
        if (proficiency >= 80) return 4;
        if (proficiency >= 30) return 3;
        return proficiency >= 10 ? 2 : 1;
    }

    private boolean grantProficiency(BattleSession session, String code, int amount, ArrayNode changes, ObjectNode combatSkill) {
        SkillProgress previous = jdbc.queryForObject("""
                SELECT level, proficiency FROM player_skills WHERE player_id=? AND skill_code=? FOR UPDATE
                """, (rs, row) -> new SkillProgress(rs.getInt("level"), rs.getInt("proficiency")), session.playerId, code);
        int gained = Math.min(amount, Integer.MAX_VALUE - previous.proficiency());
        int proficiency = previous.proficiency() + gained;
        int level = Math.max(previous.level(), combatSkill == null
                ? CultivationLevel.level(proficiency) : combatLevel(proficiency));
        if (combatSkill != null) combatSkill.put("level", level).put("proficiency", proficiency);
        boolean leveledUp = level > previous.level();
        if (gained == 0 && !leveledUp) return false;
        jdbc.update("UPDATE player_skills SET proficiency=?, level=? WHERE player_id=? AND skill_code=?",
                proficiency, level, session.playerId, code);
        var change = changes.addObject().put("skillCode", code)
                .put("name", require(session.bundle, "skills", code).path("name").asText(code)).put("gained", gained);
        if (leveledUp) change.put("newLevel", level).put("leveledUp", true);
        return leveledUp;
    }

    private void publish(BattleSession session, ObjectNode candidate) {
        candidate.put("revision", Math.incrementExact(session.state.path("revision").asInt()));
        candidate.put("updatedAt", time.now().toString());
        session.state = candidate; session.lastActivity = time.now();
        if (!"ACTIVE".equals(candidate.path("status").asText())) {
            playerBattleIndex.remove(session.playerId, candidate.path("battleId").asText());
            latestResult.put(session.playerId, candidate.path("battleId").asText());
        }
    }

    private void expireLocked(BattleSession session) {
        ObjectNode candidate = session.state.deepCopy().put("status", "EXPIRED");
        candidate.putArray("lastTurnEvents");
        BattleEngine.log(candidate, "久候未动，你已自动撤出战局。");
        transactions.executeWithoutResult(tx -> {
            PlayerEntity player = access.lockPlayer(session.playerId);
            if (candidate.path("battleId").asText().equals(player.getFlags().get("activeBattleId"))) persist(player, session, candidate);
        });
        publish(session, candidate);
    }

    @Override
    public void afterDeathDelivered(long userId, long playerId) {
        if (!deadUsers.remove(playerId, userId)) return;
        String id = playerBattleIndex.remove(playerId);
        if (id != null) sessions.remove(id);
        id = latestResult.remove(playerId);
        if (id != null) sessions.remove(id);
        deaths.finishDelivery(userId, playerId);
    }

    @Scheduled(fixedDelay = 60000)
    public void cleanup() {
        Instant cutoff = time.now().minusSeconds(900);
        for (BattleSession session : sessions.values()) if (session.lastActivity.isBefore(cutoff) && session.lock.tryLock()) {
            try {
                if (!session.lastActivity.isBefore(cutoff)) continue;
                if (session.state.path("accountDeleted").asBoolean()) afterDeathDelivered(session.userId, session.playerId);
                else if ("ACTIVE".equals(session.state.path("status").asText())) expireLocked(session);
                else { String id = session.state.path("battleId").asText(); sessions.remove(id, session); latestResult.remove(session.playerId, id); }
            } catch (RuntimeException error) { log.warn("战局清理失败 {}", session.state.path("battleId").asText(), error); }
            finally { session.lock.unlock(); }
        }
    }

    private void clearFlag(long id, String battleId) {
        jdbc.update("""
                UPDATE players SET flags=flags-'activeBattleId', vitals_updated_at=?, version=version+1
                WHERE id=? AND flags->>'activeBattleId'=?
                """, Timestamp.from(time.now()), id, battleId);
    }

    private ObjectNode initialState(String id, PlayerEntity p, String region, JsonNode monster, Map<String, Object> bundle) {
        ObjectNode state = mapper.createObjectNode().put("battleId", id).put("revision", 0).put("status", "ACTIVE")
                .put("round", 1).put("regionCode", region).put("background", require(bundle, "regions", region).path("background").asText())
                .put("updatedAt", time.now().toString());
        ObjectNode player = state.putObject("player").put("unitId", "player").put("name", p.getDaoName())
                .put("spiritRoot", p.getSpiritRoot())
                .put("portrait", AvatarAssets.portraitPath(p.getAvatarCode())).put("hp", p.getHp()).put("maxHp", p.getMaxHp())
                .put("mp", p.getMp()).put("maxMp", p.getMaxMp()).put("atk", p.getAtk()).put("def", p.getDef()).put("spd", p.getSpd()).put("shield", 0);
        player.putArray("buffs");
        var effects = EquipmentEffects.worn(jdbc, p.getId(),
                code -> require(bundle, "items", code), code -> require(bundle, "sets", code));
        player.put("thunderReduction", effects.thunderReduction());
        for (var source : effects.shields()) {
            if (source.personal() <= 0) continue;
            int shield = (int) Math.round(p.getMaxHp() * source.personal());
            player.withArray("buffs").addObject().put("code", source.code())
                    .put("name", source.name()).put("remainingRounds", 1).put("appliedRound", 1)
                    .put("damageReduction", 0).put("attackBonus", 0).put("attackReduction", 0).put("shield", shield);
            player.put("shield", player.path("shield").asInt() + shield);
        }
        JsonNode base = monster.path("baseStats");
        ObjectNode enemy = state.putObject("enemy").put("unitId", "enemy").put("name", monster.path("name").asText())
                .put("title", monster.path("title").asText()).put("portrait", monster.path("portrait").asText())
                .put("hp", base.path("maxHp").asInt()).put("maxHp", base.path("maxHp").asInt())
                .put("mp", 0).put("maxMp", 0).put("atk", base.path("atk").asInt()).put("def", base.path("def").asInt()).put("spd", base.path("spd").asInt()).put("shield", 0);
        enemy.putArray("buffs");
        ArrayNode skills = state.putArray("skills");
        jdbc.query("""
                SELECT skill_code, combat_slot, level, proficiency FROM player_skills
                WHERE player_id=? AND combat_slot IS NOT NULL ORDER BY combat_slot
                """, (rs, row) -> {
            ObjectNode config = (ObjectNode) require(bundle, "skills", rs.getString("skill_code")).deepCopy();
            if (!"COMBAT".equals(config.path("type").asText())) throw new IllegalStateException("非战斗神通占用战斗槽");
            int proficiency = rs.getInt("proficiency");
            config.put("slot", rs.getInt("combat_slot")).put("remainingCooldown", 0).put("casts", 0)
                    .put("level", Math.max(rs.getInt("level"), combatLevel(proficiency))).put("proficiency", proficiency);
            skills.add(config);
            return null;
        }, p.getId());
        ArrayNode potions = state.putArray("items");
        jdbc.query("SELECT id,item_code,quantity FROM player_items WHERE player_id=? AND status='BAG' ORDER BY id", (rs, row) -> {
            JsonNode config = require(bundle, "items", rs.getString("item_code"));
            if (config.path("usableInBattle").asBoolean()
                    && p.getRealmOrder() >= config.path("requiredRealmOrder").asInt(1)) {
                ObjectNode item = config.deepCopy(); item.put("itemId", rs.getLong("id")).put("itemCode", rs.getString("item_code"))
                        .put("quantity", rs.getInt("quantity")).put("used", 0).put("remainingCooldown", 0); potions.add(item);
            }
            return null;
        }, p.getId());
        state.putArray("lastTurnEvents");
        state.putArray("recentLogs"); state.putNull("rewards"); BattleEngine.log(state, "遭遇【" + monster.path("name").asText() + "】，请下达指令。");
        return state;
    }

    private long range(JsonNode values) {
        if (!values.isArray() || values.size() != 2 || values.get(0).asLong(-1) < 0 || values.get(1).asLong(-1) < values.get(0).asLong())
            throw new IllegalStateException("战斗奖励区间无效");
        return roll.between(values.get(0).asLong(), values.get(1).asLong());
    }
    private static JsonNode require(Map<String, Object> bundle, String table, String code) {
        if (bundle.get(table) instanceof JsonNode rows) for (JsonNode row : rows) if (code.equals(row.path("code").asText())) return row;
        throw new BusinessException(400, "战斗配置不存在：" + table + "/" + code);
    }
    private String json(Object value) {
        try { return mapper.writeValueAsString(value); } catch (JsonProcessingException error) { throw new IllegalStateException(error); }
    }
}
