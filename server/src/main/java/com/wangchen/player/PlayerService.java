package com.wangchen.player;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.wangchen.auth.UserEntity;
import com.wangchen.auth.UserMapper;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.moderation.ContentModerationService;
import com.wangchen.moderation.ModerationScene;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.skill.CultivationEffects;
import com.wangchen.idle.IdleService;
import com.wangchen.idle.StaminaRecovery;
import com.wangchen.idle.StaminaSettings;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class PlayerService {
    private final ContentModerationService moderation;
    private static final Set<String> AVATARS = Set.of(
            "actor_cultivator_cyan", "actor_cultivator_white", "actor_cultivator_elder");
    private static final List<String> SPIRIT_ROOTS = List.of(
            "METAL", "WOOD", "WATER", "FIRE", "EARTH", "THUNDER", "ICE", "WIND");
    private static final List<StartingItem> STARTING_ITEMS = List.of(
            new StartingItem("elixir_hp_small", 5),
            new StartingItem("elixir_mp_small", 3),
            new StartingItem("elixir_breakthrough", 1));
    private static final List<StartingSkill> STARTING_SKILLS = List.of(
            new StartingSkill("cult_basic_breath", true, null),
            new StartingSkill("skill_sword_qi", false, 1),
            new StartingSkill("skill_qi_shield", false, 2));

    private final PlayerMapper playerMapper;
    private final UserMapper userMapper;
    private final JdbcTemplate jdbc;
    private final TimeProvider timeProvider;
    private final GameDataRegistry gameData;
    private final CultivationEffects cultivation;
    private final StaminaSettings staminaSettings;
    private final SecureRandom random = new SecureRandom();

    public PlayerService(PlayerMapper playerMapper, UserMapper userMapper, JdbcTemplate jdbc,
                         TimeProvider timeProvider, GameDataRegistry gameData, CultivationEffects cultivation) {
        this(playerMapper, userMapper, jdbc, timeProvider, gameData, cultivation,
                new StaminaSettings(StaminaRecovery.SECONDS_PER_POINT));
    }

    public PlayerService(PlayerMapper playerMapper, UserMapper userMapper, JdbcTemplate jdbc,
                         TimeProvider timeProvider, GameDataRegistry gameData, CultivationEffects cultivation,
                         StaminaSettings staminaSettings) {
        this(playerMapper, userMapper, jdbc, timeProvider, gameData, cultivation, staminaSettings,
                new ContentModerationService(jdbc, timeProvider));
    }

    @Autowired
    public PlayerService(PlayerMapper playerMapper, UserMapper userMapper, JdbcTemplate jdbc,
                         TimeProvider timeProvider, GameDataRegistry gameData, CultivationEffects cultivation,
                         StaminaSettings staminaSettings,
                         ContentModerationService moderation) {
        this.moderation = moderation;
        this.playerMapper = playerMapper;
        this.userMapper = userMapper;
        this.jdbc = jdbc;
        this.timeProvider = timeProvider;
        this.gameData = gameData;
        this.cultivation = cultivation;
        this.staminaSettings = staminaSettings;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> create(String suppliedDaoName, String avatarCode) {
        long userId = StpUtil.getLoginIdAsLong();
        String daoName = normalizeDaoName(suppliedDaoName);
        if (avatarCode == null || !AVATARS.contains(avatarCode)) {
            throw new BusinessException(400, "请选择有效的修士形象");
        }

        // Serializes creation for the account before checking or granting anything.
        if (userMapper.lockById(userId) == null) {
            throw new BusinessException(401, "账号不存在，请重新登录");
        }
        requireActiveUser(userId);
        if (playerMapper.selectByUserId(userId) != null) {
            throw new BusinessException(409, "该账号已有角色");
        }

        moderation.check(userId, null, ModerationScene.DAO_NAME, daoName);
        JsonNode realm = gameData.require("realms", "LIANQI_1");
        gameData.require("regions", "wild_bluestone");
        for (StartingItem item : STARTING_ITEMS) {
            gameData.require("items", item.code());
        }
        for (StartingSkill skill : STARTING_SKILLS) {
            gameData.require("skills", skill.code());
        }

        Instant now = timeProvider.now();
        PlayerEntity player = new PlayerEntity();
        player.setUserId(userId);
        player.setDaoName(daoName);
        player.setAvatarCode(avatarCode);
        player.setSpiritRoot(SPIRIT_ROOTS.get(random.nextInt(SPIRIT_ROOTS.size())));
        player.setRealmCode("LIANQI_1");
        player.setRealmOrder(requiredInt(realm, "order", 1));
        player.setExp(0L);
        player.setSpiritStones(0L);
        player.setStamina(100);
        player.setMaxStamina(100);
        player.setStaminaUpdatedAt(now);
        player.setVitalsUpdatedAt(now);
        JsonNode stats = realm.path("baseStats");
        player.setMaxHp(requiredInt(stats, "maxHp", 1));
        player.setHp(player.getMaxHp());
        player.setMaxMp(Math.toIntExact(PlayerStatCalculator.rootStat(player.getSpiritRoot(), "maxMp", requiredInt(stats, "maxMp", 0))));
        player.setMp(player.getMaxMp());
        player.setAtk(Math.toIntExact(PlayerStatCalculator.rootStat(player.getSpiritRoot(), "atk", requiredInt(stats, "atk", 0))));
        player.setDef(Math.toIntExact(PlayerStatCalculator.rootStat(player.getSpiritRoot(), "def", requiredInt(stats, "def", 0))));
        player.setSpd(Math.toIntExact(PlayerStatCalculator.rootStat(player.getSpiritRoot(), "spd", requiredInt(stats, "spd", 1))));
        player.setIdleRegionCode("wild_bluestone");
        player.setIdleSettledAt(now);
        player.setFlags(Map.of());
        player.setVersion(0);
        player.setLastOnlineAt(now);
        player.setCreatedAt(now);
        try {
            playerMapper.insert(player);
        } catch (DuplicateKeyException exception) {
            // Do not query the failed PostgreSQL transaction; allow rollback.
            throw new BusinessException(409, "道号已被使用或该账号已有角色");
        }

        grantStartingResources(player.getId(), now);
        return snapshot(player);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> me() {
        long userId = StpUtil.getLoginIdAsLong();
        requireActiveUser(userId);
        var ids = jdbc.queryForList("SELECT id FROM players WHERE user_id=? FOR NO KEY UPDATE", Long.class, userId);
        if (!ids.isEmpty()) Vitals.settle(jdbc, ids.getFirst(), timeProvider.now());
        PlayerEntity player = playerMapper.selectByUserId(userId);
        if (player == null) {
            throw new BusinessException(404, "尚未创建角色");
        }
        return snapshot(player);
    }

    private void requireActiveUser(long userId) {
        UserEntity user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(401, "账号不存在，请重新登录");
        }
        if (!Integer.valueOf(1).equals(user.getStatus())) {
            throw new BusinessException(403, "账号已停用");
        }
    }

    private void grantStartingResources(long playerId, Instant now) {
        Timestamp timestamp = Timestamp.from(now);
        for (StartingItem item : STARTING_ITEMS) {
            jdbc.update("""
                    INSERT INTO player_items
                        (player_id, item_code, category, quantity, status, extra_data, version, updated_at)
                    VALUES (?, ?, 'ELIXIR', ?, 'BAG', '{}'::jsonb, 0, ?)
                    """, playerId, item.code(), item.quantity(), timestamp);
        }
        for (StartingSkill skill : STARTING_SKILLS) {
            jdbc.update("""
                    INSERT INTO player_skills
                        (player_id, skill_code, level, proficiency, is_main_cultivation, combat_slot)
                    VALUES (?, ?, 1, 0, ?, ?)
                    """, playerId, skill.code(), skill.mainCultivation(), skill.combatSlot());
        }
        jdbc.update("""
                INSERT INTO player_region_progress (player_id, region_code, updated_at)
                VALUES (?, 'wild_bluestone', ?)
                """, playerId, timestamp);
        jdbc.update("""
                INSERT INTO economy_logs (player_id, source_type, delta_stones, item_changes, created_at)
                VALUES (?, 'CREATE_PLAYER', 0,
                    '[{"itemCode":"elixir_hp_small","quantity":5},
                      {"itemCode":"elixir_mp_small","quantity":3},
                      {"itemCode":"elixir_breakthrough","quantity":1}]'::jsonb, ?)
                """, playerId, timestamp);
    }

    private Map<String, Object> snapshot(PlayerEntity player) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", player.getId());
        result.put("userId", player.getUserId());
        result.put("daoName", player.getDaoName());
        result.put("avatarCode", player.getAvatarCode());
        result.put("sectName", player.getSectName());
        result.put("sectTitle", player.getSectTitle());
        result.put("alchemyRank", player.getAlchemyRank());
        result.put("vitalsUpdatedAt", player.getVitalsUpdatedAt());
        result.put("mutedUntil", player.getMutedUntil());
        result.put("spiritRoot", player.getSpiritRoot());
        result.put("realmCode", player.getRealmCode());
        result.put("realmOrder", player.getRealmOrder());
        result.put("exp", player.getExp());
        result.put("spiritStones", player.getSpiritStones());
        result.put("stamina", player.getStamina());
        result.put("maxStamina", player.getMaxStamina());
        result.put("staminaUpdatedAt", player.getStaminaUpdatedAt());
        result.put("staminaRecoverySeconds", staminaSettings.recoverySeconds());
        result.put("hp", player.getHp());
        result.put("maxHp", player.getMaxHp());
        result.put("mp", player.getMp());
        result.put("maxMp", player.getMaxMp());
        result.put("atk", player.getAtk());
        result.put("def", player.getDef());
        result.put("spd", player.getSpd());
        result.put("idleRegionCode", player.getIdleRegionCode());
        result.put("idleSettledAt", player.getIdleSettledAt());
        result.put("idleServerTime", timeProvider.now().toEpochMilli());
        result.put("idleExpRemainder", player.getIdleExpRemainder());
        result.put("idleStonesRemainder", player.getIdleStonesRemainder());
        result.put("expBuffStartedAt", player.getExpBuffStartedAt());
        result.put("expBuffUntil", player.getExpBuffUntil());
        result.put("expBuffRatio", player.getExpBuffRatio());
        JsonNode idleRegion = gameData.require("regions", player.getIdleRegionCode());
        result.put("idleExpPerSec", idleRegion.path("idleExpPerSec").decimalValue()
                .multiply(cultivation.idleExpMultiplier(player.getId())));
        result.put("idleStonesPerSec", idleRegion.path("idleStonesPerSec").decimalValue());
        result.put("maxOfflineSeconds", IdleService.MAX_OFFLINE_SECONDS);
        result.put("version", player.getVersion());
        result.put("lastOnlineAt", player.getLastOnlineAt());
        result.put("createdAt", player.getCreatedAt());
        result.put("activeTribulation", player.getFlags() == null ? null : player.getFlags().get("activeTribulation"));
        result.put("items", items(player.getId()));
        result.put("skills", skills(player.getId()));
        result.put("elixirUsage", elixirUsage(player.getId()));
        Map<String, Object> flags = player.getFlags() == null ? Map.of() : player.getFlags();
        Map<String, Boolean> stories = new LinkedHashMap<>();
        if (flags.get("storyFlags") instanceof Map<?, ?> values)
            values.forEach((key, value) -> stories.put(key.toString(), Boolean.parseBoolean(String.valueOf(value))));
        else if (flags.get("storyFlags") instanceof List<?> legacy)
            legacy.forEach(key -> stories.put(key.toString(), true));
        Map<String, Integer> met = new LinkedHashMap<>();
        if (flags.get("metNpcs") instanceof Map<?, ?> counts)
            counts.forEach((key, value) -> { if (value instanceof Number n) met.put(key.toString(), n.intValue()); });
        result.put("storyFlags", Map.copyOf(stories));
        result.put("metNpcs", Map.copyOf(met));
        result.put("unlockedRegions", unlockedRegions(player));
        return result;
    }

    private List<Map<String, Object>> items(long playerId) {
        return jdbc.query("SELECT * FROM player_items WHERE player_id = ? ORDER BY id", (rs, row) -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", rs.getLong("id"));
            item.put("playerId", rs.getLong("player_id"));
            item.put("itemCode", rs.getString("item_code"));
            item.put("category", rs.getString("category"));
            item.put("quantity", rs.getInt("quantity"));
            item.put("equipSlot", rs.getString("equip_slot"));
            item.put("status", rs.getString("status"));
            item.put("extraData", PlayerJsonTypeHandler.readObject(rs.getString("extra_data")));
            item.put("version", rs.getInt("version"));
            item.put("updatedAt", rs.getTimestamp("updated_at").toInstant());
            return item;
        }, playerId);
    }

    private Map<String, Integer> elixirUsage(long playerId) {
        Map<String, Integer> counts = gameData.readView().initialElixirUsage();
        jdbc.query("SELECT item_code, used_count FROM player_elixir_usage WHERE player_id=?",
                rs -> { counts.put(rs.getString("item_code"), rs.getInt("used_count")); }, playerId);
        return counts;
    }

    private List<Map<String, Object>> skills(long playerId) {
        return jdbc.query("SELECT * FROM player_skills WHERE player_id = ? ORDER BY id", (rs, row) -> {
            Map<String, Object> skill = new LinkedHashMap<>();
            skill.put("id", rs.getLong("id"));
            skill.put("playerId", rs.getLong("player_id"));
            skill.put("skillCode", rs.getString("skill_code"));
            skill.put("level", rs.getInt("level"));
            skill.put("proficiency", rs.getInt("proficiency"));
            skill.put("isMainCultivation", rs.getBoolean("is_main_cultivation"));
            skill.put("combatSlot", rs.getObject("combat_slot", Integer.class));
            return skill;
        }, playerId);
    }

    private List<Map<String, Object>> unlockedRegions(PlayerEntity player) {
        List<Map<String, Object>> unlocked = new ArrayList<>();
        Object regionData = gameData.bundle().get("regions");
        if (!(regionData instanceof JsonNode regions) || !regions.isArray()) {
            throw new IllegalStateException("Missing regions game-data array");
        }
        for (JsonNode region : regions) {
            addOpenRegion(unlocked, region.path("code").asText(),
                    region.path("name").asText(), region.path("type").asText(),
                    region.path("requiredRealmOrder").asInt(Integer.MAX_VALUE), player);
        }
        return unlocked;
    }

    private static void addOpenRegion(List<Map<String, Object>> unlocked, String code,
                                      String name, String type, int requiredOrder, PlayerEntity player) {
        if ("OPEN_WORLD".equals(type) && player.getRealmOrder() >= requiredOrder) {
            unlocked.add(Map.of("code", code, "name", name, "type", type,
                    "requiredRealmOrder", requiredOrder, "unlocked", true));
        }
    }

    private static int requiredInt(JsonNode source, String field, int minimum) {
        JsonNode value = source.path(field);
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() < minimum) {
            throw new IllegalStateException("Invalid initial realm configuration: " + field);
        }
        return value.intValue();
    }

    private static String normalizeDaoName(String suppliedDaoName) {
        if (suppliedDaoName == null) {
            throw new BusinessException(400, "请输入道号");
        }
        String daoName = suppliedDaoName.strip();
        int length = daoName.codePointCount(0, daoName.length());
        if (length < 2 || length > 10 || daoName.codePoints().anyMatch(Character::isISOControl)) {
            throw new BusinessException(400, "道号须为 2 至 10 个字符，且不能包含控制字符");
        }
        return daoName;
    }

    private record StartingItem(String code, int quantity) { }
    private record StartingSkill(String code, boolean mainCultivation, Integer combatSlot) { }
}
