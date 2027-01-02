package com.wangchen.gamedata;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.ApiResponse;
import com.wangchen.common.BusinessException;
import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

/** Validates the complete configuration before atomically publishing a new version. */
@Component
public class GameDataRegistry {
    private static final Logger log = LoggerFactory.getLogger(GameDataRegistry.class);
    private static final List<String> COLLECTIONS = List.of("realms", "regions", "skills", "items", "monsters",
            "events", "npcs", "story_lines", "bosses", "sets", "solo_dungeons");
    private final ObjectMapper mapper;
    private final ResourceLoader resources;
    private volatile Snapshot snapshot;

    public GameDataRegistry(ObjectMapper mapper, ResourceLoader resources) {
        this.mapper = mapper;
        this.resources = resources;
    }

    @PostConstruct
    public void initialize() {
        reload();
    }

    public synchronized String reload() {
        Map<String, JsonNode> tables = new LinkedHashMap<>();
        Map<String, Map<String, JsonNode>> indexes = new LinkedHashMap<>();
        try {
            for (String collection : COLLECTIONS) {
                JsonNode rows;
                try (InputStream input = resources.getResource("classpath:game-data/" + collection + ".json").getInputStream()) {
                    rows = mapper.readTree(input);
                }
                check(rows != null && rows.isArray() && !rows.isEmpty(), collection + " 必须是非空数组");
                Map<String, JsonNode> index = new LinkedHashMap<>();
                for (JsonNode row : rows) {
                    String code = text(row, "code");
                    text(row, "name");
                    check(index.putIfAbsent(code, row) == null, collection + " 存在重复 code: " + code);
                }
                tables.put(collection, rows);
                indexes.put(collection, Map.copyOf(index));
            }
            validate(tables, indexes);
            // versionHash is also the bundle ETag. Invalidate cached bodies when the envelope changes.
            String version = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(mapper.writeValueAsBytes(ApiResponse.ok(tables))));
            snapshot = new Snapshot(Map.copyOf(tables), Map.copyOf(indexes), version);
            log.info("静态配置已加载，版本 {}，境界 {} / 地区 {} / 事件 {}", version.substring(0, 12),
                    tables.get("realms").size(), tables.get("regions").size(), tables.get("events").size());
            return version;
        } catch (IOException | NoSuchAlgorithmException error) {
            throw new IllegalStateException("无法加载游戏配置", error);
        }
    }

    public JsonNode require(String collection, String code) {
        return readView().require(collection, code);
    }

    /** One operation can pin a complete immutable version across a concurrent reload. */
    public ReadView readView() { return new ReadView(current()); }

    public Map<String, Object> bundle() { return readView().bundle(); }

    public static final class ReadView {
        private final Snapshot snapshot;
        private ReadView(Snapshot snapshot) { this.snapshot = snapshot; }

        public JsonNode require(String collection, String code) {
            Map<String, JsonNode> index = snapshot.indexes().get(collection);
            JsonNode row = index == null ? null : index.get(code);
            if (row == null) {
                throw new BusinessException(40000, "未知游戏配置：" + collection + "/" + code);
            }
            return row.deepCopy();
        }

        public JsonNode collection(String name) {
            return snapshot.tables().get(name).deepCopy();
        }

        public Map<String, Integer> initialElixirUsage() {
            Map<String, Integer> result = new LinkedHashMap<>();
            for (JsonNode item : snapshot.tables().get("items"))
                if ("PERMANENT_STAT".equals(item.at("/useEffect/type").asText()))
                    result.put(item.path("code").asText(), 0);
            return result;
        }

        public Map<String, Object> bundle() {
            Map<String, Object> bundle = new LinkedHashMap<>();
            bundle.put("versionHash", snapshot.version());
            for (String collection : COLLECTIONS) {
                String key = switch (collection) {
                    case "story_lines" -> "storyLines";
                    case "solo_dungeons" -> "soloDungeons";
                    default -> collection;
                };
                bundle.put(key, snapshot.tables().get(collection).deepCopy());
            }
            return bundle;
        }
    }

    private Snapshot current() {
        Snapshot current = snapshot;
        if (current == null) throw new IllegalStateException("静态配置尚未初始化");
        return current;
    }

    private static final Set<String> SPECIAL_EFFECTS = Set.of("battleStartShieldMaxHpRatio",
            "tribulationDamageReduction", "teamStartShield", "thunderReduction", "raidDamageBonus");
    private static final Set<String> STATS = Set.of("maxHp", "maxMp", "atk", "def", "spd");

    private static void validateRatios(JsonNode values, Set<String> allowed) {
        check(values.isObject(), "装备或套装效果必须为对象");
        values.fieldNames().forEachRemaining(key -> {
            check(allowed.contains(key), "未知装备或套装效果 " + key);
            ratio(values, key);
        });
    }

    private static void validateSets(Map<String, JsonNode> tables, Map<String, Map<String, JsonNode>> indexes) {
        Map<String, Set<String>> slots = new LinkedHashMap<>();
        for (var item : tables.get("items")) {
            if (!item.has("setCode")) continue;
            check("EQUIP".equals(item.path("category").asText()), "只有装备可以归入套装");
            String code = text(item, "setCode");
            reference(indexes, "sets", code);
            slots.computeIfAbsent(code, k -> new HashSet<>()).add(text(item, "equipSlot"));
        }
        for (var set : tables.get("sets")) {
            String code = text(set, "code");
            check(slots.getOrDefault(code, Set.of()).size() >= 3, code + " 须覆盖至少三个槽位");
            var tiers = set.path("bonuses");
            check(tiers.isArray() && tiers.size() == 2, code + " 须配置两件及三件共鸣");
            int pieces = 2;
            for (var tier : tiers) {
                positiveInt(tier, "pieces");
                check(tier.path("pieces").asInt() == pieces++ && tier.size() == 3, code + " 共鸣配置无效");
                validateRatios(tier.path("statPercent"), STATS);
                validateRatios(tier.path("specialEffects"), SPECIAL_EFFECTS);
                check(!tier.path("statPercent").isEmpty() || !tier.path("specialEffects").isEmpty(), code + " 共鸣为空");
            }
        }
    }

    private static void validate(Map<String, JsonNode> tables, Map<String, Map<String, JsonNode>> indexes) {
        validateSets(tables, indexes);
        Set<Integer> orders = new HashSet<>();
        for (JsonNode realm : tables.get("realms")) {
            positiveInt(realm, "order");
            check(orders.add(realm.path("order").intValue()), "境界顺序不能重复");
            positiveLong(realm, "expRequired");
            ratio(realm, "breakthroughRate");
            nonnegativeInt(realm, "breakthroughStones");
            ratio(realm, "pillBonusCap");
            ratio(realm, "failureExpLossRatio");
            if (realm.has("tribulation")) {
                JsonNode gate = realm.path("tribulation");
                text(gate, "name");
                positiveInt(gate, "totalWaves");
                positiveInt(gate, "baseDamage");
                ratio(gate, "increment");
                check(realm.path("order").asInt() < tables.get("realms").size(), "最高境界不可配置天劫");
            }
            JsonNode stats = realm.path("baseStats");
            positiveInt(stats, "maxHp");
            positiveInt(stats, "spd");
            for (String stat : List.of("maxMp", "atk", "def")) nonnegativeInt(stats, stat);
        }
        for (int order = 1; order <= orders.size(); order++) {
            check(orders.contains(order), "境界顺序必须从 1 连续递增");
        }
        for (JsonNode region : tables.get("regions")) {
            allowed(region, "type", Set.of("OPEN_WORLD", "SECRET_REALM"));
            check(orders.contains(region.path("requiredRealmOrder").asInt()), "地区解锁境界不存在");
            text(region, "background");
            nonnegative(region, "idleExpPerSec");
            nonnegative(region, "idleStonesPerSec");
            positiveInt(region, "exploreStaminaCost");
            if ("SECRET_REALM".equals(region.path("type").asText())) {
                JsonNode rule = region.path("teamUnlockRule");
                positiveInt(rule, "minTeamSize");
                if (rule.has("keyItemCode")) {
                    String key = text(rule, "keyItemCode");
                    reference(indexes, "items", key);
                    check("TOKEN".equals(indexes.get("items").get(key).path("category").asText()), "秘境钥匙须为信物");
                }
                check(region.path("teamUnlockRule").path("minTeamSize").asInt() >= 2, "秘境需至少两人组队");
            }
        }
        for (JsonNode skill : tables.get("skills")) {
            allowed(skill, "rarity", Set.of("COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY"));
            allowed(skill, "type", Set.of("CULTIVATION", "COMBAT"));
            nonnegativeInt(skill, "mpCost");
            nonnegativeInt(skill, "cooldown");
            nonnegative(skill, "damageMultiplier");
            if ("COMBAT".equals(skill.path("type").asText())) {
                battleEffect(skill.path("effect"), Set.of("DAMAGE", "SHIELD_AND_DAMAGE_REDUCTION", "HEAL"));
            }
            text(skill, "icon");
            positiveInt(skill, "unlockRealmOrder");
            check(orders.contains(skill.path("unlockRealmOrder").asInt()), "功法解锁境界不存在");
            if (skill.has("targetScope")) allowed(skill, "targetScope", Set.of("SELF", "TEAM"));
            if ("TEAM".equals(skill.path("targetScope").asText())) {
                JsonNode effect = skill.path("effect");
                allowed(effect, "type", Set.of("HEAL", "SHIELD_AND_DAMAGE_REDUCTION"));
                if ("HEAL".equals(effect.path("type").asText())) {
                    ratio(effect, "teamHealRatio"); ratio(effect, "reviveRatio");
                } else {
                    ratio(effect, "teamShieldRatio"); ratio(effect, "teamReduction");
                }
            }
            if (skill.has("passiveBonus")) {
                JsonNode bonus = skill.path("passiveBonus");
                check(bonus.isObject(), "被动加成必须为对象");
                for (String field : List.of("maxHpFlat", "maxMpFlat", "atkFlat", "defFlat", "spdFlat"))
                    if (bonus.has(field)) nonnegativeInt(bonus, field);
                if (bonus.has("idleExpMultiplier")) ratio(bonus, "idleExpMultiplier");
            }
        }
        for (JsonNode item : tables.get("items")) {
            allowed(item, "rarity", Set.of("COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY"));
            allowed(item, "category", Set.of("ELIXIR", "EQUIP", "MATERIAL", "TOKEN"));
            positiveInt(item, "marketBasePrice");
            check(item.path("marketBasePrice").asInt() <= 99_999_999, "坊市基准价超过寄售上限");
            text(item, "icon");
            check(item.path("usableInBattle").isBoolean(), "物品需声明 usableInBattle");
            if (item.has("requiredRealmOrder")) {
                positiveInt(item, "requiredRealmOrder");
                check(orders.contains(item.path("requiredRealmOrder").asInt()), "物品所需境界不存在");
            }
            if (item.has("learnsSkillCode")) reference(indexes, "skills", item.path("learnsSkillCode").asText());
            if ("EQUIP".equals(item.path("category").asText())) {
                if (item.has("recycleStones")) positiveLong(item, "recycleStones");
                if (item.has("specialEffects")) validateRatios(item.get("specialEffects"), SPECIAL_EFFECTS);
                allowed(item, "equipSlot", Set.of("WEAPON", "ARMOR", "ACCESSORY", "ARTIFACT"));
                JsonNode stats = item.path("baseStats");
                check(stats.isObject(), "装备基础属性必须为对象");
                stats.fieldNames().forEachRemaining(field -> {
                    check(STATS.contains(field), "无效装备属性 " + field);
                    nonnegativeInt(stats, field);
                });
                nonnegativeInt(item, "affixRollCount");
                JsonNode pool = item.path("affixPool");
                check(pool.isArray(), "装备词条池必须为数组");
                if (Set.of("EPIC", "LEGENDARY").contains(item.path("rarity").asText()))
                    check(pool.size() >= 2, "地品和天品装备须可解锁双词条");
                check(item.path("affixRollCount").asInt() <= pool.size(), "词条数不能超过词条池");
                Set<String> affixCodes = new HashSet<>();
                for (JsonNode affix : pool) {
                    check(affixCodes.add(text(affix, "code")), "装备词条 code 不能重复");
                    text(affix, "name");
                    allowed(affix, "stat", Set.of("maxHp", "maxMp", "atk", "def", "spd"));
                    nonnegativeInt(affix, "min"); nonnegativeInt(affix, "max");
                    check(affix.path("max").asInt() >= affix.path("min").asInt(), "词条上下限倒置");
                    positiveInt(affix, "weight");
                }
            }
            if (item.has("breakthroughBonus")) ratio(item, "breakthroughBonus");
            JsonNode effect = item.path("useEffect");
            if (effect.has("shieldMaxHpRatio")) ratio(effect, "shieldMaxHpRatio");
            if ("EXP_BUFF".equals(effect.path("type").asText())) {
                check("ELIXIR".equals(item.path("category").asText())
                        && !item.path("usableInBattle").asBoolean() && !item.path("usableInRaid").asBoolean(),
                        "历练增益须为非战斗丹药");
                nonnegative(effect, "ratio");
                double boost = effect.path("ratio").asDouble();
                check(boost > 0 && boost <= 2, "悟道香加成须大于 0 且不超过 2");
                positiveInt(effect, "durationHours");
                positiveInt(effect, "maxHours");
                int duration = effect.path("durationHours").asInt(), cap = effect.path("maxHours").asInt();
                check(duration <= 12 && cap >= duration && cap <= 48,
                        "悟道灵香时长配置无效");
            }
            if ("PERMANENT_STAT".equals(effect.path("type").asText())) {
                positiveInt(effect, "maxUseCount");
                JsonNode bonuses = effect.path("stats");
                check(bonuses.isObject() && !bonuses.isEmpty(), "永久属性丹须至少提升一个属性");
                bonuses.fieldNames().forEachRemaining(field -> {
                    check(STATS.contains(field), "无效永久丹药属性 " + field);
                    positiveInt(bonuses, field);
                });
            }
            if ("SPD_BUFF".equals(effect.path("type").asText())) {
                ratio(effect, "spdBonusRatio"); positiveInt(effect, "durationRounds");
            }
            if ("BERSERK_BUFF".equals(effect.path("type").asText())) {
                ratio(effect, "attackBonus"); ratio(effect, "critBonus"); positiveInt(effect, "durationRounds");
            }
            if ("THUNDER_WARD".equals(effect.path("type").asText())) ratio(effect, "value");
            if (item.path("usableInRaid").asBoolean()) {
                check("ELIXIR".equals(item.path("category").asText()), "秘境丹药必须为丹药分类");
                allowed(effect, "type", Set.of("RAID_REVIVE", "RAID_IMMORTAL_TEA", "HEAL", "RESTORE_MP", "DUAL_RECOVERY", "SHIELD_BUFF", "BERSERK_BUFF"));
                positiveInt(item, "combatUseLimit"); nonnegativeInt(item, "combatCooldown");
                if ("RAID_REVIVE".equals(effect.path("type").asText())) {
                    check(!item.path("usableInBattle").asBoolean(), "还魂露限秘境使用");
                    ratio(effect, "reviveRatio"); ratio(effect, "maxHpRatio");
                } else if ("RAID_IMMORTAL_TEA".equals(effect.path("type").asText())) {
                    ratio(effect, "maxHpRatio"); ratio(effect, "maxMpRatio"); ratio(effect, "attackBonus");
                    ratio(effect, "damageReduction"); positiveInt(effect, "durationRounds");
                }
            }
            if (item.path("usableInBattle").booleanValue()) {
                positiveInt(item, "combatUseLimit");
                nonnegativeInt(item, "combatCooldown");
                battleEffect(effect, Set.of("HEAL", "RESTORE_MP", "DUAL_RECOVERY", "ATTACK_BUFF", "DEFENSE_BUFF", "SPD_BUFF", "BERSERK_BUFF", "RAID_IMMORTAL_TEA", "SHIELD_BUFF"));
            }
            if ("DUAL_RECOVERY".equals(effect.path("type").asText())) {
                nonnegativeInt(effect, "flatHp");
                nonnegativeInt(effect, "flatMp");
                ratio(effect, "maxHpRatio");
                ratio(effect, "maxMpRatio");
                check(effect.path("flatHp").asInt() > 0 || effect.path("flatMp").asInt() > 0
                        || effect.path("maxHpRatio").asDouble() > 0 || effect.path("maxMpRatio").asDouble() > 0,
                        "双回丹的恢复量不能全为零");
            }
            if (effect.isObject() && Set.of("HEAL", "RESTORE_MP").contains(effect.path("type").asText())) {
                nonnegativeInt(effect, "flatAmount");
                ratio(effect, "HEAL".equals(effect.path("type").asText()) ? "maxHpRatio" : "maxMpRatio");
            }
        }
        for (JsonNode monster : tables.get("monsters")) {
            positiveInt(monster.path("baseStats"), "maxHp");
            positiveInt(monster.path("baseStats"), "spd");
            nonnegative(monster.path("baseStats"), "atk");
            nonnegative(monster.path("baseStats"), "def");
            for (JsonNode region : monster.path("regionCodes")) reference(indexes, "regions", region.asText());
            JsonNode skills = monster.path("skills");
            check(skills.isArray(), "怪物 skills 必须为数组");
            for (JsonNode skill : skills) {
                battleEffect(skill, Set.of("DAMAGE", "DEFENSE_BUFF", "HEAL_AND_SHIELD"));
                if ("DAMAGE".equals(skill.path("type").asText())) nonnegative(skill, "damageMultiplier");
            }
            JsonNode rewards = monster.path("rewards");
            nonnegativeLongRange(rewards, "expRange");
            nonnegativeLongRange(rewards, "spiritStonesRange");
            check(monster.path("drops").isArray(), "怪物 drops 必须为数组");
            for (JsonNode drop : monster.path("drops")) {
                if (drop.has("broadcast")) check(drop.path("broadcast").isBoolean(), "掉落 broadcast 必须为布尔值");
                reference(indexes, "items", text(drop, "itemCode"));
                ratio(drop, "chance");
                positiveIntRange(drop, "quantityRange");
            }
        }
        Set<String> guarded = new HashSet<>();
        for (JsonNode boss : tables.get("bosses")) {
            String region = text(boss, "regionCode");
            reference(indexes, "regions", region);
            JsonNode config = indexes.get("regions").get(region);
            check("SECRET_REALM".equals(config.path("type").asText()) && guarded.add(region), "秘境首领配置重复或地区错误");
            text(config.path("teamUnlockRule"), "keyItemCode");
            text(boss, "portrait"); text(boss, "title");
            check(orders.contains(boss.path("recommendedRealmOrder").asInt()), "首领推荐境界不存在");
            for (String stat : List.of("maxHp", "atk", "def", "spd")) positiveInt(boss.path("baseStats"), stat);
            for (int size = 2; size <= 4; size++) check(boss.path("sizeHpScale").path("" + size).asDouble() > 0, "人数倍率缺失");
            check(boss.path("phases").isArray() && boss.path("phases").size() == 2, "首领需配置两次转场");
            double threshold = 1;
            for (JsonNode phase : boss.path("phases")) {
                ratio(phase, "hpRatio"); ratio(phase, "attackBonus"); text(phase, "text");
                check(phase.path("hpRatio").asDouble() < threshold, "阶段血量须依次递减");
                threshold = phase.path("hpRatio").asDouble();
            }
            check(boss.path("skills").size() == 3 && boss.at("/skills/2/telegraph").asBoolean(), "首领须有三招且末招蓄力");
            check(!boss.at("/skills/0/telegraph").asBoolean() && !boss.at("/skills/1/telegraph").asBoolean(), "仅末招可蓄力");
            for (JsonNode skill : boss.path("skills")) {
                if (skill.hasNonNull("debuff")) {
                    ratio(skill.get("debuff"), "attackReduction"); positiveInt(skill.get("debuff"), "durationRounds");
                }
                allowed(skill, "targetType", Set.of("SINGLE", "ALL", "HIGHEST_ATK", "TWO_RANDOM"));
                text(skill, "name"); nonnegative(skill, "damageMultiplier");
                if (skill.path("telegraph").asBoolean()) text(skill, "vfxCode");
            }
            JsonNode rewards = boss.path("rewards");
            nonnegativeLongRange(rewards, "expRange"); nonnegativeLongRange(rewards, "spiritStonesRange");
            for (JsonNode drop : rewards.path("drops")) {
                reference(indexes, "items", text(drop, "itemCode"));
                ratio(drop, "chance"); positiveIntRange(drop, "quantityRange");
            }
        }
        for (JsonNode region : tables.get("regions")) if ("SECRET_REALM".equals(region.path("type").asText()))
            check(guarded.contains(region.path("code").asText()), "秘境缺少首领");
        for (JsonNode dungeon : tables.get("solo_dungeons")) validateSoloDungeon(dungeon, orders, indexes);
        for (JsonNode event : tables.get("events")) {
            reference(indexes, "regions", text(event, "regionCode"));
            allowed(event, "type", Set.of("GATHER", "LORE", "CHOICE", "COMBAT"));
            positiveInt(event, "weight");
            text(event, "text");
            if (event.has("monsterCode")) reference(indexes, "monsters", text(event, "monsterCode"));
            for (String field : List.of("npcCode", "npcName", "npcTitle", "npcPortrait", "storyLine", "requiredStoryFlag", "setsStoryFlag"))
                if (event.has(field)) text(event, field);
            if (event.has("npcCode")) {
                String code = text(event, "npcCode");
                reference(indexes, "npcs", code);
                JsonNode npc = indexes.get("npcs").get(code);
                for (String field : List.of("Name", "Title", "Portrait")) {
                    String key = "npc" + field;
                    check(!event.has(key) || event.path(key).equals(npc.path(field.toLowerCase(java.util.Locale.ROOT))),
                            "奇遇与人物档案不符：" + code + "/" + key);
                }
            }
            if (event.has("storyChapter")) positiveInt(event, "storyChapter");
            if (event.has("onceOnly")) check(event.path("onceOnly").isBoolean(), "onceOnly 必须为布尔值");
            if ("COMBAT".equals(event.path("type").asText())) text(event, "monsterCode");
            if (event.has("alternateMonster")) {
                JsonNode alternate = event.path("alternateMonster");
                check("COMBAT".equals(event.path("type").asText()) && event.path("weight").asInt() % 2 == 0,
                        "双妖兽事件须为偶数权重的战斗");
                String code = text(alternate, "monsterCode");
                reference(indexes, "monsters", code);
                JsonNode monster = indexes.get("monsters").get(code);
                positiveInt(alternate, "minRealmOrder");
                text(alternate, "text");
                check(alternate.path("minRealmOrder").equals(monster.path("minRealmOrder"))
                        && java.util.stream.StreamSupport.stream(monster.path("regionCodes").spliterator(), false).anyMatch(event.path("regionCode")::equals),
                        "备选妖兽的地区或境界不符：" + code);
            }
            if ("CHOICE".equals(event.path("type").asText())) {
                JsonNode choices = event.path("choices");
                check(choices.isArray() && choices.size() >= 2 && choices.size() <= 3, "奇遇必须有 2 至 3 个选项");
                Set<String> choicesSeen = new HashSet<>();
                for (JsonNode choice : choices) {
                    check(choicesSeen.add(text(choice, "code")), "奇遇选项 code 不能重复");
                    text(choice, "text");
                    if (choice.has("outcomeText")) text(choice, "outcomeText");
                    if (choice.has("costStones")) nonnegativeLong(choice, "costStones");
                    rewards(indexes, choice.path("rewards"));
                    if (choice.has("monsterCode")) reference(indexes, "monsters", text(choice, "monsterCode"));
                }
            }
            rewards(indexes, event.path("rewards"));
        }
        for (JsonNode npc : tables.get("npcs")) {
            for (String field : List.of("title", "clue", "bio")) text(npc, field);
            String portrait = text(npc, "portrait");
            check(portrait.startsWith("npcs/") && portrait.matches("npcs/[\\p{L}\\p{N}_-]+\\.png"),
                    "人物立绘路径无效");
            JsonNode regions = npc.path("regionCodes");
            check(regions.isArray() && !regions.isEmpty(), "人物须有常驻地区");
            for (JsonNode region : regions) reference(indexes, "regions", region.asText());
        }
        for (JsonNode line : tables.get("story_lines")) {
            String npc = text(line, "npcCode");
            reference(indexes, "npcs", npc);
            JsonNode chapters = line.path("chapters");
            check(chapters.isArray() && !chapters.isEmpty(), "奇缘须有章节");
            int number = 0;
            String previous = "";
            for (JsonNode chapter : chapters) {
                String eventCode = text(chapter, "eventCode");
                reference(indexes, "events", eventCode);
                JsonNode event = indexes.get("events").get(eventCode);
                String region = text(chapter, "regionCode");
                reference(indexes, "regions", region);
                int order = indexes.get("regions").get(region).path("requiredRealmOrder").asInt();
                text(chapter, "name");
                text(chapter, "summary");
                String flag = text(chapter, "flag");
                number++;
                check(chapter.path("chapter").asInt() == number && event.path("storyChapter").asInt() == number
                        && line.path("code").equals(event.path("storyLine")) && npc.equals(event.path("npcCode").asText())
                        && previous.equals(event.path("requiredStoryFlag").asText()) && flag.equals(event.path("setsStoryFlag").asText())
                        && region.equals(event.path("regionCode").asText())
                        && chapter.path("requiredRealmOrder").asInt() == Math.max(order, event.path("minRealmOrder").asInt(1)),
                        "奇缘章节与事件不符：" + eventCode);
                previous = flag;
            }
        }
        reference(indexes, "realms", "LIANQI_1");
        reference(indexes, "regions", "wild_bluestone");
    }

    private static void battleEffect(JsonNode effect, Set<String> supported) {
        check(effect.isObject(), "战斗效果必须为对象");
        String type = text(effect, "type");
        check(supported.contains(type), "未支持的战斗效果 " + type);
        switch (type) {
            case "HEAL" -> ratio(effect, "maxHpRatio");
            case "RESTORE_MP" -> ratio(effect, "maxMpRatio");
            case "SHIELD_AND_DAMAGE_REDUCTION", "SHIELD_BUFF" -> {
                ratio(effect, "shieldMaxHpRatio");
                ratio(effect, "damageReduction");
                positiveInt(effect, "durationRounds");
            }
            case "DEFENSE_BUFF" -> {
                ratio(effect, "damageReduction");
                positiveInt(effect, "durationRounds");
            }
            case "HEAL_AND_SHIELD" -> {
                ratio(effect, "healMaxHpRatio");
                ratio(effect, "shieldMaxHpRatio");
            }
            case "ATTACK_BUFF" -> {
                ratio(effect, "value");
                positiveInt(effect, "durationRounds");
            }
            case "SPD_BUFF" -> { ratio(effect, "spdBonusRatio"); positiveInt(effect, "durationRounds"); }
            case "BERSERK_BUFF" -> { ratio(effect, "attackBonus"); ratio(effect, "critBonus"); positiveInt(effect, "durationRounds"); }
            case "RAID_IMMORTAL_TEA" -> { ratio(effect, "maxHpRatio"); ratio(effect, "maxMpRatio"); ratio(effect, "attackBonus"); ratio(effect, "damageReduction"); positiveInt(effect, "durationRounds"); }
            default -> { /* DAMAGE uses the enclosing skill damageMultiplier. */ }
        }
        if (effect.has("flatAmount")) nonnegativeInt(effect, "flatAmount");
        for (String field : List.of("defIgnoreRatio", "bonusCritChance", "spdBonusRatio",
                "healMaxHpRatio", "restoreMpRatio", "rootRecoveryBonusRatio", "rootShieldBonusRatio")) {
            if (effect.has(field)) ratio(effect, field);
        }
        if ("DAMAGE".equals(type)) {
            if (effect.has("shieldMaxHpRatio")) ratio(effect, "shieldMaxHpRatio");
            if (effect.has("damageReduction")) ratio(effect, "damageReduction");
            if (effect.has("shieldMaxHpRatio") || effect.has("damageReduction") || effect.has("spdBonusRatio"))
                positiveInt(effect, "durationRounds");
            if (effect.has("healTarget")) {
                allowed(effect, "healTarget", Set.of("LOWEST_HP_ALLY", "SELF"));
                ratio(effect, "healMaxHpRatio");
            }
        }
        // HEAL_AND_SHIELD may omit durationRounds and use the engine default.
        if (effect.has("durationRounds")) positiveInt(effect, "durationRounds");
    }

    private static JsonNode rangePair(JsonNode row, String field) {
        JsonNode range = row.path(field);
        check(range.isArray() && range.size() == 2, field + " 必须为有序二元区间");
        return range;
    }

    private static void validateSoloDungeon(JsonNode dungeon, Set<Integer> orders,
                                            Map<String, Map<String, JsonNode>> indexes) {
        check(text(dungeon, "code").length() <= 48, "单人秘境 code 过长");
        text(dungeon, "description");
        positiveInt(dungeon, "requiredRealmOrder");
        check(orders.contains(dungeon.path("requiredRealmOrder").asInt()), "单人秘境所需境界不存在");
        for (String field : List.of("staminaCost", "dailyFreeAttempts", "maxRoundsPerWave")) positiveInt(dungeon, field);
        nonnegativeInt(dungeon, "dailyExtraLimit");
        String pass = text(dungeon, "extraPassItemCode");
        reference(indexes, "items", pass);
        check("TOKEN".equals(indexes.get("items").get(pass).path("category").asText()), "单人秘境加次物品须为令牌");
        text(dungeon, "background");
        JsonNode boss = dungeon.path("boss");
        for (String field : List.of("name", "title", "portrait")) text(boss, field);
        for (String stat : List.of("maxHp", "atk", "def", "spd")) positiveInt(boss.path("baseStats"), stat);
        JsonNode waves = dungeon.path("waves");
        check(waves.isArray() && !waves.isEmpty(), "单人秘境至少需要一波敌人");
        for (JsonNode wave : waves) {
            text(wave, "name");
            nonnegative(wave, "scale");
            check(wave.path("scale").asDouble() > 0, "单人秘境波次倍率须大于 0");
        }
        JsonNode rewards = dungeon.path("rewards");
        nonnegativeLongRange(rewards, "expRange");
        nonnegativeLongRange(rewards, "spiritStonesRange");
        check(rewards.path("drops").isArray(), "单人秘境掉落须为数组");
        for (JsonNode drop : rewards.path("drops")) {
            reference(indexes, "items", text(drop, "itemCode"));
            ratio(drop, "chance");
            positiveIntRange(drop, "quantityRange");
            if (drop.has("broadcast")) check(drop.path("broadcast").isBoolean(), "掉落 broadcast 必须为布尔值");
        }
        JsonNode firstClear = dungeon.path("firstClearMail");
        nonnegativeLong(firstClear, "spiritStones");
        check(firstClear.path("items").isArray(), "单人秘境首通附件须为数组");
        for (JsonNode item : firstClear.path("items")) {
            reference(indexes, "items", text(item, "itemCode"));
            positiveInt(item, "quantity");
        }
    }

    private static void nonnegativeLongRange(JsonNode row, String field) {
        JsonNode range = rangePair(row, field);
        for (JsonNode value : range) {
            check(value.isIntegralNumber() && value.canConvertToLong() && value.longValue() >= 0,
                    "无效非负 long 区间 " + field);
        }
        check(range.get(0).longValue() <= range.get(1).longValue(), field + " 区间上下限倒置");
    }

    private static void positiveIntRange(JsonNode row, String field) {
        JsonNode range = rangePair(row, field);
        for (JsonNode value : range) {
            check(value.isIntegralNumber() && value.canConvertToInt() && value.intValue() > 0,
                    "无效正 int 区间 " + field);
        }
        check(range.get(0).intValue() <= range.get(1).intValue(), field + " 区间上下限倒置");
    }

    private static void rewards(Map<String, Map<String, JsonNode>> indexes, JsonNode rewards) {
        if (rewards.isMissingNode() || rewards.isNull()) return;
        check(rewards.isObject(), "奖励必须为对象");
        for (String field : List.of("exp", "spiritStones")) if (rewards.has(field)) nonnegative(rewards, field);
        for (JsonNode item : rewards.path("items")) {
            reference(indexes, "items", text(item, "itemCode"));
            positiveInt(item, "quantity");
            if (item.has("maxQuantity")) {
                positiveInt(item, "maxQuantity");
                check(item.path("maxQuantity").asInt() >= item.path("quantity").asInt(), "奖励数量范围倒置");
            }
            if (item.has("chance")) ratio(item, "chance");
        }
    }

    private static void reference(Map<String, Map<String, JsonNode>> indexes, String collection, String code) {
        check(indexes.get(collection).containsKey(code), "配置引用不存在：" + collection + "/" + code);
    }

    private static String text(JsonNode row, String field) {
        JsonNode value = row.path(field);
        check(value.isTextual() && !value.textValue().isBlank(), "缺少文本字段 " + field);
        return value.textValue();
    }

    private static void allowed(JsonNode row, String field, Set<String> values) {
        check(values.contains(text(row, field)), "不支持的 " + field + "：" + row.path(field));
    }

    private static void nonnegative(JsonNode row, String field) {
        JsonNode value = row.path(field);
        check(value.isNumber() && Double.isFinite(value.doubleValue()) && value.doubleValue() >= 0, "无效非负数 " + field);
    }

    private static void nonnegativeLong(JsonNode row, String field) {
        JsonNode value = row.path(field);
        check(value.isIntegralNumber() && value.canConvertToLong() && value.longValue() >= 0, "无效非负 long " + field);
    }

    private static void positiveInt(JsonNode row, String field) {
        JsonNode value = row.path(field);
        check(value.isIntegralNumber() && value.canConvertToInt() && value.intValue() > 0, "无效正整数 " + field);
    }

    private static void nonnegativeInt(JsonNode row, String field) {
        JsonNode value = row.path(field);
        check(value.isIntegralNumber() && value.canConvertToInt() && value.intValue() >= 0, "无效非负整数 " + field);
    }

    private static void positiveLong(JsonNode row, String field) {
        JsonNode value = row.path(field);
        check(value.isIntegralNumber() && value.canConvertToLong() && value.longValue() > 0, "无效正整数 " + field);
    }

    private static void ratio(JsonNode row, String field) {
        nonnegative(row, field);
        check(row.path(field).doubleValue() <= 1, "概率超出范围：" + field);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException("游戏配置校验失败：" + message);
    }

    private record Snapshot(Map<String, JsonNode> tables, Map<String, Map<String, JsonNode>> indexes, String version) { }
}

