package com.wangchen.gamedata;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.ResourceLoader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GameDataRegistryTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private Map<String, byte[]> files;
    private GameDataRegistry registry;

    @BeforeEach
    void loadRealConfiguration() throws IOException {
        files = new LinkedHashMap<>();
        for (String collection : List.of("realms", "regions", "skills", "items", "monsters", "events", "npcs",
                "story_lines", "bosses", "sets", "solo_dungeons")) {
            try (var input = new ClassPathResource("game-data/" + collection + ".json").getInputStream()) {
                files.put("classpath:game-data/" + collection + ".json", input.readAllBytes());
            }
        }
        ResourceLoader loader = mock(ResourceLoader.class);
        when(loader.getResource(anyString())).thenAnswer(invocation ->
                new ByteArrayResource(files.get(invocation.getArgument(0, String.class))));
        registry = new GameDataRegistry(mapper, loader);
        registry.initialize();
    }

    @Test
    void thunderWoodDropsAndThreeChapterCodexMatchTheMidTierProgression() {
        for (String code : List.of("monster_stone_golem", "monster_spirit_deer")) {
            boolean deer = code.equals("monster_spirit_deer");
            JsonNode drops = registry.require("monsters", code).path("drops");
            assertThat(drops).filteredOn(d -> d.path("itemCode").asText().equals("mat_thunder_wood"))
                    .singleElement().satisfies(drop -> {
                        assertThat(drop.path("chance").asDouble()).isEqualTo(deer ? 0.32 : 0.18);
                        assertThat(drop.path("quantityRange").toString()).isEqualTo(deer ? "[1,2]" : "[1,1]");
                    });
        }
        var lines = (JsonNode) registry.bundle().get("storyLines");
        assertThat(lines.at("/0/chapters")).extracting(c -> c.path("requiredRealmOrder").asInt()).containsExactly(1, 3, 7);
    }

    @Test
    void sixStoryLinesAndIncenseSources() throws IOException {
        var lines = registry.readView().collection("story_lines");
        assertThat(lines).hasSize(6);
        assertThat(registry.readView().collection("events"))
                .filteredOn(e -> e.has("storyLine") && !e.path("storyLine").equals(lines.get(0).path("code")))
                .hasSize(12).allSatisfy(e -> {
                    assertThat(e.path("onceOnly").asBoolean()).isTrue();
                    assertThat(registry.require("npcs", e.path("npcCode").asText()).path("regionCodes"))
                            .contains(e.path("regionCode"));
                });
        var incense = registry.require("items", "item_incense_exp_boost");
        assertThat(incense.at("/useEffect/ratio").asDouble()).isEqualTo(.5);
        for (String file : List.of("recipes", "sect_shop")) {
            try (var stream = new ClassPathResource("game-data/" + file + ".json").getInputStream()) {
                boolean recipe = file.equals("recipes");
                assertThat(mapper.readTree(stream)).filteredOn(row -> row.path(recipe ? "outputItemCode" : "itemCode").equals(incense.path("code")))
                        .singleElement().satisfies(row -> {
                            if (recipe) {
                                assertThat(row.path("materials")).hasSize(3);
                                assertThat(row.path("spiritStones").asInt()).isEqualTo(65);
                                assertThat(row.path("requiredRealmOrder").asInt()).isEqualTo(4);
                            } else {
                                assertThat(row.path("weeklyLimit").asInt()).isEqualTo(3);
                                assertThat(row.path("contributionCost").asInt()).isEqualTo(85);
                                assertThat(row.path("requiredVein").asInt()).isEqualTo(2);
                            }
                        });
            }
        }
    }

    @Test
    void tribulationNamesMatchTheirWaveCounts() {
        Map<Integer, String> counts = Map.of(4, "四", 6, "六", 7, "七", 9, "九", 12, "十二");
        for (JsonNode realm : registry.readView().collection("realms")) {
            if (!realm.has("tribulation")) continue;
            JsonNode gate = realm.path("tribulation");
            int waves = gate.path("totalWaves").asInt();
            assertThat(gate.path("name").asText()).as(realm.path("code").asText()).startsWith(counts.get(waves) + "道");
        }
    }

    @Test
    void realConfigurationIsCompleteAndVersionIsStable() {
        Map<String, Object> bundle = registry.bundle();
        assertThat((JsonNode) bundle.get("realms")).hasSize(24);
        assertThat((JsonNode) bundle.get("regions")).hasSize(24);
        assertThat((JsonNode) bundle.get("events")).hasSize(112);
        assertThat((JsonNode) bundle.get("monsters")).hasSize(14);
        assertThat((JsonNode) bundle.get("npcs")).hasSize(6);
        assertThat(((JsonNode) bundle.get("storyLines")).at("/0/chapters")).hasSize(3);
        assertThat((JsonNode) bundle.get("items")).hasSize(252);
        assertThat((JsonNode) bundle.get("sets")).hasSize(4);
        assertThat((JsonNode) bundle.get("bosses")).hasSize(12);
        assertThat((JsonNode) bundle.get("soloDungeons")).hasSize(8);
        Path projectRoot = Path.of("").toAbsolutePath();
        if (!Files.isDirectory(projectRoot.resolve("web/public/assets/icons")))
            projectRoot = projectRoot.resolve("..").normalize();
        Path iconDirectory = projectRoot.resolve("web/public/assets/icons");
        Path assetDirectory = iconDirectory.getParent();
        for (JsonNode region : (JsonNode) bundle.get("regions")) {
            assertLocalAsset(assetDirectory, region, "/background");
            if ("OPEN_WORLD".equals(region.path("type").asText()))
                assertLocalAsset(assetDirectory, region, "/idleCover");
        }
        for (JsonNode boss : (JsonNode) bundle.get("bosses")) {
            assertLocalAsset(assetDirectory, boss, "/portrait");
        }
        for (JsonNode dungeon : (JsonNode) bundle.get("soloDungeons")) {
            assertLocalAsset(assetDirectory, dungeon, "/background");
            assertLocalAsset(assetDirectory, dungeon, "/boss/portrait");
        }
        for (JsonNode asset : (JsonNode) bundle.get("items")) {
            assertThat(asset.path("name").asText("")).as(asset.path("code").asText()).isNotBlank();
            String icon = asset.path("icon").asText();
            assertThat(icon).as(asset.path("code").asText()).matches("[\\p{L}\\p{N}_-]+\\.png");
            assertThat(Files.isRegularFile(iconDirectory.resolve(icon))).as(asset.path("code").asText()).isTrue();
        }
        for (JsonNode asset : (JsonNode) bundle.get("skills")) {
            String icon = asset.path("icon").asText();
            assertThat(icon).as(asset.path("code").asText()).matches("[\\p{L}\\p{N}_-]+\\.png");
            assertThat(Files.isRegularFile(iconDirectory.resolve(icon))).as(asset.path("code").asText()).isTrue();
        }
        for (String code : java.util.List.of("mat_spirit_dew", "mat_earth_ember", "mat_monster_core", "equip_wind_pendant",
                "equip_azure_jade", "equip_ember_orb", "equip_sword_box")) {
            assertThat(registry.require("items", code).path("icon").asText()).isNotBlank();
            assertThat(bundle.get("monsters").toString() + bundle.get("events")).contains(code);
        }
        assertThat(bundle.get("versionHash").toString()).matches("[a-f0-9]{64}");
        assertThat(registry.reload()).isEqualTo(bundle.get("versionHash"));
    }

    @Test
    void everyMarketBasePriceIsAValidWholeUnitPrice() throws IOException {
        for (var item : registry.readView().collection("items")) {
            assertThat(item.path("marketBasePrice").asInt()).as(item.path("code").asText()).isBetween(1, 99_999_999);
        }
        for (String invalid : new String[]{null, "0", "3.5", "100000000"}) {
            assertFieldRejected("items", "mat_spirit_herb", "", "marketBasePrice", invalid);
        }
    }

    @Test
    void dualRecoveryAndIncenseUseBoundedParameters() throws IOException {
        String dual = "elixir_dual_small", incense = "elixir_saint_incense";
        for (String field : List.of("flatHp", "flatMp")) {
            assertFieldRejected("items", dual, "/useEffect", field, "-1");
            assertFieldRejected("items", dual, "/useEffect", field, "1.5");
        }
        for (String field : List.of("maxHpRatio", "maxMpRatio"))
            assertFieldRejected("items", dual, "/useEffect", field, "1.01");
        assertFieldRejected("items", dual, "", "useEffect", """
                {"type":"DUAL_RECOVERY","flatHp":0,"flatMp":0,"maxHpRatio":0,"maxMpRatio":0}
                """);
        for (String ratio : List.of("0", "2.01")) assertFieldRejected("items", incense, "/useEffect", "ratio", ratio);
        for (String duration : List.of("0", "13")) assertFieldRejected("items", incense, "/useEffect", "durationHours", duration);
        for (String cap : List.of("2", "49")) assertFieldRejected("items", incense, "/useEffect", "maxHours", cap);
    }

    @Test
    void validatesSetMembershipTiersAndEffectsBeforeReload() throws IOException {
        assertFieldRejected("items", "equip_thunder_plate", "", "setCode", "\"missing\"");
        assertFieldRejected("items", "mat_star_sand", "", "setCode", "\"set_thunder_sovereign\"");
        assertFieldRejected("sets", "set_thunder_sovereign", "/bonuses/1", "pieces", "2");
        assertFieldRejected("sets", "set_xuanwu_aegis", "/bonuses/0/statPercent", "atkFlat", "0.2");
        assertFieldRejected("sets", "set_dragon_flame", "/bonuses/1/specialEffects", "speed", "0.1");
        assertFieldRejected("sets", "set_primordial_dao", "/bonuses/1/specialEffects", "raidDamageBonus", "1.1");
    }

    @Test
    void allPreviouslySingleSourceDropsAndNewEquipmentHaveAlternatives() {
        var view = registry.readView();
        Map<String, Set<String>> sources = new java.util.HashMap<>();
        for (var table : List.of("monsters", "bosses", "events")) {
            for (var source : view.collection(table)) {
                var code = source.path("code").asText();
                for (var item : source.findValues("itemCode"))
                    sources.computeIfAbsent(item.asText(), k -> new java.util.HashSet<>()).add(code);
            }
        }
        for (String suffix : List.of("talisman_heal", "azure_cultivation", "lotus_rain", "purple_star", "xuanwu_array"))
            assertThat(sources.get("book_" + suffix)).as(suffix).hasSizeGreaterThanOrEqualTo(2);
        var slots = new java.util.HashMap<String, Integer>();
        for (var item : view.collection("items")) {
            if (!"EQUIP".equals(item.path("category").asText())) continue;
            slots.merge(item.path("equipSlot").asText(), 1, Integer::sum);
            String code = item.path("code").asText();
            if (code.equals("equip_immortal_aegis")) continue; // The other source is the weekly sect reward.
            if (item.path("requiredRealmOrder").asInt() >= 3)
                assertThat(sources.get(code)).as(code).hasSizeGreaterThanOrEqualTo(2);
        }
        assertThat(slots).isEqualTo(Map.of("WEAPON", 10, "ARMOR", 10, "ACCESSORY", 9, "ARTIFACT", 9));
    }

    @Test
    void endgameBundleHasTwelveScalableGuardiansAndFourteenRuinEvents() {
        JsonNode bosses = registry.readView().collection("bosses");
        assertThat(bosses).extracting(b -> b.at("/baseStats/maxHp").asInt())
                .containsExactly(2400, 7800, 24000, 62000, 135000, 310000, 720000,
                        11500, 62000, 240000, 560000, 1180000);
        for (JsonNode boss : bosses) {
            assertThat(boss.at("/sizeHpScale/2").asDouble()).isEqualTo(1.0);
            assertThat(boss.at("/sizeHpScale/3").asDouble()).isEqualTo(1.4);
            assertThat(boss.at("/sizeHpScale/4").asDouble()).isEqualTo(1.8);
            assertThat(boss.at("/skills/2/telegraph").asBoolean()).isTrue();
        }
        assertThat(registry.readView().collection("events"))
                .filteredOn(e -> !e.has("storyLine") && e.path("regionCode").asText().equals("nine_heavens_ruin"))
                .extracting(e -> e.path("type").asText())
                .containsExactlyInAnyOrder("CHOICE", "CHOICE", "COMBAT", "COMBAT", "LORE", "LORE",
                        "GATHER", "GATHER", "GATHER", "GATHER", "GATHER", "COMBAT", "LORE", "CHOICE");
    }

    @Test
    void booksHaveIndependentIconsAndDistinctLearnableSkillsAndAllTopTierDropsAnnounce() {
        var view = registry.readView();
        var skills = view.collection("skills");
        assertThat(skills).filteredOn(s -> s.path("type").asText().equals("COMBAT")).hasSize(15);
        assertThat(skills).filteredOn(s -> s.path("type").asText().equals("CULTIVATION")).hasSize(10);
        var loot = new java.util.HashSet<String>();
        for (String table : List.of("monsters", "bosses")) {
            for (JsonNode source : view.collection(table)) {
                for (JsonNode drop : source.at(table.equals("monsters") ? "/drops" : "/rewards/drops")) {
                    String code = drop.path("itemCode").asText();
                    loot.add(code);
                    if (Set.of("equip_lotus_whisk", "equip_xuanwu_armor", "equip_primordial_sword",
                            "equip_creation_jade_disc", "book_void_sword_fall", "book_azure_lotus_heart",
                            "book_immortal_ascension").contains(code))
                        assertThat(drop.path("broadcast").asBoolean()).as(code).isTrue();
                }
            }
        }
        Set<String> bookIcons = new java.util.HashSet<>();
        for (String suffix : List.of("metal_sword_array", "wind_blade", "earth_bastion", "water_mirror",
                "wood_vine_bloom", "void_sword_fall", "blazing_yang", "xuanwu_breath", "wind_cloud",
                "azure_lotus_heart", "immortal_ascension")) {
            var book = view.require("items", "book_" + suffix);
            String icon = book.path("icon").asText();
            assertThat(icon).matches("[\\p{L}\\p{N}_-]+\\.png");
            bookIcons.add(icon);
            assertThat(book.path("learnsSkillCode").asText()).isIn("skill_" + suffix, "cult_" + suffix);
            assertThat(loot).contains("book_" + suffix);
        }
        assertThat(bookIcons).hasSize(11);
        assertThat(loot).contains("equip_crimson_saber", "equip_earth_jade_pendant", "equip_iron_bagua_disc",
                "equip_thunder_silk_armor", "equip_mountain_halberd", "equip_star_river_pendant",
                "equip_lotus_whisk", "equip_xuanwu_armor", "equip_primordial_sword", "equip_creation_jade_disc");
    }

    @ParameterizedTest
    @CsvSource({
            "monster_demon_wolf,elixir_hp_small,.12,1",
            "monster_demon_wolf,elixir_mp_small,.08,1",
            "monster_stone_golem,elixir_hp_small,.10,1",
            "monster_stone_golem,elixir_mp_small,.08,1",
            "monster_spirit_deer,elixir_hp_small,.12,1",
            "monster_spirit_deer,elixir_mp_small,.10,1",
            "monster_stone_golem,mat_jade_marrow,.28,2",
            "monster_spirit_deer,mat_jade_marrow,.40,2",
            "monster_thunder_leopard,mat_frost_lotus,.36,2",
            "monster_flame_wyrm,mat_phoenix_feather,.32,1",
            "boss_ancient_flame_dragon,mat_phoenix_feather,.85,2",
            "monster_celestial_puppet,mat_immortal_jade,.40,1",
            "monster_void_phoenix,mat_immortal_jade,.65,2",
            "boss_chaos_demon_lord,mat_immortal_jade,.90,3"
    })
    void itemsDropAtTheDesignedRate(String source, String code, double chance, int maximum) {
        boolean boss = source.startsWith("boss_");
        var drops = registry.require(boss ? "bosses" : "monsters", source).at(boss ? "/rewards/drops" : "/drops");
        assertThat(drops).filteredOn(drop -> code.equals(drop.path("itemCode").asText()))
                .singleElement().satisfies(drop -> {
                    assertThat(drop.path("chance").asDouble()).isEqualTo(chance);
                    assertThat(drop.at("/quantityRange/0").asInt()).isOne();
                    assertThat(drop.at("/quantityRange/1").asInt()).isEqualTo(maximum);
                });
    }

    @Test
    void permanentPillDefaultsAndLifetimeCapMatchTheProfile() {
        var usage = registry.readView().initialElixirUsage();
        assertThat(usage).hasSize(21).containsEntry("elixir_perm_yuanying", 0);
        assertThat(usage.keySet().stream().mapToInt(code ->
                registry.require("items", code).at("/useEffect/maxUseCount").asInt()).sum()).isEqualTo(166);
        JsonNode effect = registry.require("items", "elixir_perm_yuanying").path("useEffect");
        assertThat(effect.path("maxUseCount").asInt()).isEqualTo(8);
        assertThat(effect.at("/stats/maxHp").asInt() * 8).isEqualTo(280);
        assertThat(effect.at("/stats/atk").asInt() * 8).isEqualTo(48);
        assertThat(effect.at("/stats/def").asInt() * 8).isEqualTo(40);
    }

    @Test
    void secretRealmPreviewsReferenceTheirOwnKeys() {
        Map.of("secret_sword_tomb", "token_secret_key",
                "secret_thunder_palace", "token_key_thunder_palace",
                "secret_dragon_ruin", "token_key_dragon_ruin",
                "secret_chaos_gate", "token_key_chaos_gate",
                "secret_nether_abyss", "token_key_nether_abyss",
                "secret_jade_palace", "token_key_jade_palace",
                "secret_primordial_hall", "token_key_primordial_hall").forEach((region, key) ->
                assertThat(registry.require("regions", region).at("/teamUnlockRule/keyItemCode").asText())
                        .as(region).isEqualTo(key));
    }

    @Test
    void onlyStarredHighRealmDropsAreBroadcast() {
        Map<String, Set<String>> expected = Map.of(
                "monster_thunder_leopard", Set.of("equip_thunder_spear", "equip_frost_armor",
                        "token_key_thunder_palace", "book_frost_prison", "equip_thunder_silk_armor", "equip_thunder_crown"),
                "monster_flame_wyrm", Set.of("equip_tribulation_jade", "equip_nine_nether_seal",
                        "item_substitute_doll", "token_key_dragon_ruin", "book_fire_lotus", "equip_mountain_halberd"),
                "monster_void_sword_spirit", Set.of("equip_chaos_lotus_lamp", "equip_nine_heavens_sword",
                        "token_key_chaos_gate", "book_chaos_sutra", "book_star_aegis",
                        "equip_lotus_whisk", "book_azure_lotus_heart", "equip_dragon_scale_robe"));
        expected.forEach((monster, codes) -> {
            var announced = new java.util.ArrayList<String>();
            for (JsonNode drop : registry.require("monsters", monster).path("drops")) {
                if (drop.path("broadcast").asBoolean()) announced.add(drop.path("itemCode").asText());
            }
            assertThat(announced).as(monster).containsExactlyInAnyOrderElementsOf(codes);
        });
    }

    @Test
    void rejectBrokenTribulationsAndSecretKeysBeforePublishing() throws IOException {
        Object version = registry.bundle().get("versionHash");
        ArrayNode realms = read("realms");
        ObjectNode gate = (ObjectNode) realms.get(3).path("tribulation");
        gate.put("totalWaves", 0);
        replace("realms", realms);
        assertThatThrownBy(registry::reload).hasMessageContaining("totalWaves");
        gate.put("totalWaves", 3);
        ((ObjectNode) realms.get(3)).put("breakthroughStones", -1);
        replace("realms", realms);
        assertThatThrownBy(registry::reload).hasMessageContaining("breakthroughStones");
        ((ObjectNode) realms.get(3)).put("breakthroughStones", 30);
        replace("realms", realms);
        ArrayNode regions = read("regions");
        ((ObjectNode) regions.get(6).path("teamUnlockRule")).put("keyItemCode", "mat_monster_core");
        replace("regions", regions);
        assertThatThrownBy(registry::reload).hasMessageContaining("秘境钥匙");
        assertThat(registry.bundle().get("versionHash")).isEqualTo(version);
    }

    @Test
    void invalidReloadKeepsPreviouslyPublishedVersion() throws IOException {
        Object previousVersion = registry.bundle().get("versionHash");
        ArrayNode events = read("events");
        ((ObjectNode) events.get(0)).put("regionCode", "missing_region");
        replace("events", events);

        assertThatThrownBy(registry::reload).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("missing_region");
        assertThat(registry.bundle().get("versionHash")).isEqualTo(previousVersion);
        assertThat(registry.require("events", "wild_herb_patch").path("regionCode").asText())
                .isEqualTo("wild_bluestone");
    }

    @Test
    void duplicateCodesAreRejectedBeforePublication() throws IOException {
        ArrayNode items = read("items");
        items.add(items.get(0).deepCopy());
        replace("items", items);

        assertThatThrownBy(registry::reload).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("重复 code");
    }

    @Test
    void callSitesCannotMutatePublishedConfiguration() {
        ((ObjectNode) registry.require("realms", "LIANQI_1")).put("order", 999);
        ((ArrayNode) registry.bundle().get("regions")).removeAll();

        assertThat(registry.require("realms", "LIANQI_1").path("order").asInt()).isEqualTo(1);
        assertThat((JsonNode) registry.bundle().get("regions")).hasSize(24);
    }

    @Test
    void invalidEquipmentRangesAndFractionalStatsCannotBePublished() throws IOException {
        Object version = registry.bundle().get("versionHash");
        ArrayNode items = read("items");
        ObjectNode sword = (ObjectNode) items.get(3);
        ((ObjectNode) sword.path("affixPool").get(0)).put("min", 99);
        replace("items", items);
        assertThatThrownBy(registry::reload).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("词条上下限倒置");
        assertThat(registry.bundle().get("versionHash")).isEqualTo(version);
        ((ObjectNode) sword.path("affixPool").get(0)).put("min", 2);
        ((ObjectNode) sword.path("baseStats")).put("atk", 1.5);
        replace("items", items);
        assertThatThrownBy(registry::reload).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("无效非负整数");
    }

    @Test
    void passiveAndBreakthroughProbabilitiesAreValidated() throws IOException {
        ArrayNode skills = read("skills");
        ((ObjectNode) skills.get(0).path("passiveBonus")).put("idleExpMultiplier", -0.1);
        replace("skills", skills);
        assertThatThrownBy(registry::reload).isInstanceOf(IllegalStateException.class);
        ((ObjectNode) skills.get(0).path("passiveBonus")).put("idleExpMultiplier", 0.05);
        replace("skills", skills);
        ArrayNode items = read("items");
        ((ObjectNode) items.get(2)).put("breakthroughBonus", 1.1);
        replace("items", items);
        assertThatThrownBy(registry::reload).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("概率超出范围");
    }

    @ParameterizedTest
    @MethodSource("nonnegativeBattleIntegerFields")
    void battleCostsAndCooldownsRequireNonnegativeInts(String collection, String code, String path, String field)
            throws IOException {
        for (String invalid : new String[] {null, "null", "-1", "0.5", "1.0", "2147483648", "\"1\"", "true", "[]", "{}"}) {
            assertFieldRejected(collection, code, path, field, invalid);
        }
    }

    static Stream<Arguments> nonnegativeBattleIntegerFields() {
        return Stream.of(
                Arguments.of("skills", "skill_sword_qi", "", "mpCost"),
                Arguments.of("skills", "skill_sword_qi", "", "cooldown"),
                Arguments.of("items", "elixir_hp_small", "", "combatCooldown"));
    }

    @ParameterizedTest
    @MethodSource("positiveBattleIntegerFields")
    void battleUseLimitsAndBuffDurationsRequirePositiveInts(String collection, String code, String path, String field)
            throws IOException {
        for (String invalid : new String[] {null, "null", "0", "-1", "0.5", "1.0", "2147483648", "\"2\"", "true"}) {
            assertFieldRejected(collection, code, path, field, invalid);
        }
    }

    static Stream<Arguments> positiveBattleIntegerFields() {
        return Stream.of(
                Arguments.of("items", "elixir_hp_small", "", "combatUseLimit"),
                Arguments.of("skills", "skill_qi_shield", "/effect", "durationRounds"),
                Arguments.of("monsters", "monster_stone_golem", "/skills/0", "durationRounds"),
                Arguments.of("items", "elixir_minor_tonic", "/useEffect", "durationRounds"));
    }

    @ParameterizedTest
    @MethodSource("battleRatioFields")
    void battleRatiosAndDropChancesRequireNumbersInUnitInterval(String collection, String code, String path, String field)
            throws IOException {
        for (String invalid : new String[] {null, "null", "-0.01", "1.01", "1e400", "\"0.5\"", "true", "[]", "{}"}) {
            assertFieldRejected(collection, code, path, field, invalid);
        }
    }

    static Stream<Arguments> battleRatioFields() {
        return Stream.of(
                Arguments.of("skills", "skill_talisman_heal", "/effect", "maxHpRatio"),
                Arguments.of("skills", "skill_qi_shield", "/effect", "shieldMaxHpRatio"),
                Arguments.of("skills", "skill_qi_shield", "/effect", "damageReduction"),
                Arguments.of("monsters", "monster_stone_golem", "/skills/0", "damageReduction"),
                Arguments.of("monsters", "monster_spirit_deer", "/skills/0", "healMaxHpRatio"),
                Arguments.of("monsters", "monster_spirit_deer", "/skills/0", "shieldMaxHpRatio"),
                Arguments.of("items", "elixir_hp_small", "/useEffect", "maxHpRatio"),
                Arguments.of("items", "elixir_mp_small", "/useEffect", "maxMpRatio"),
                Arguments.of("items", "elixir_minor_tonic", "/useEffect", "value"),
                Arguments.of("monsters", "monster_demon_wolf", "/drops/0", "chance"));
    }

    @ParameterizedTest
    @MethodSource("battleEffectTypes")
    void unsupportedBattleEffectsAreRejectedInEachContext(String collection, String code, String path, Set<String> supported)
            throws IOException {
        for (String invalid : new String[] {null, "null", "1", "true", "\"\"", "\"UNKNOWN\""}) {
            assertFieldRejected(collection, code, path, "type", invalid);
        }
        for (String type : List.of("PASSIVE", "DAMAGE", "SHIELD_AND_DAMAGE_REDUCTION", "HEAL",
                "RESTORE_MP", "ATTACK_BUFF", "DEFENSE_BUFF", "HEAL_AND_SHIELD", "BREAKTHROUGH_RATE_BONUS")) {
            if (!supported.contains(type)) {
                assertFieldRejected(collection, code, path, "type", mapper.writeValueAsString(type));
            }
        }
    }

    static Stream<Arguments> battleEffectTypes() {
        return Stream.of(
                Arguments.of("skills", "skill_sword_qi", "/effect", Set.of("DAMAGE", "SHIELD_AND_DAMAGE_REDUCTION", "HEAL")),
                Arguments.of("monsters", "monster_demon_wolf", "/skills/0", Set.of("DAMAGE", "DEFENSE_BUFF", "HEAL_AND_SHIELD")),
                Arguments.of("items", "elixir_hp_small", "/useEffect", Set.of("HEAL", "RESTORE_MP", "ATTACK_BUFF")));
    }

    @Test
    void malformedBattleEffectObjectsAndMonsterArraysCannotBypassValidation() throws IOException {
        for (String invalid : new String[] {null, "null", "[]", "1", "\"DAMAGE\""}) {
            assertFieldRejected("skills", "skill_sword_qi", "", "effect", invalid);
            assertFieldRejected("items", "elixir_hp_small", "", "useEffect", invalid);
        }
        for (String field : List.of("skills", "drops")) {
            for (String invalid : new String[] {null, "null", "{}", "1"}) {
                assertFieldRejected("monsters", "monster_demon_wolf", "", field, invalid);
            }
        }
        for (String invalid : List.of("[null]", "[[]]", "[1]")) {
            assertFieldRejected("monsters", "monster_demon_wolf", "", "skills", invalid);
        }
    }

    @Test
    void recoveryAmountsAndDamageMultipliersRejectInvalidNumbers() throws IOException {
        for (String invalid : new String[] {null, "null", "-1", "0.5", "2147483648", "\"60\"", "true"}) {
            assertFieldRejected("items", "elixir_hp_small", "/useEffect", "flatAmount", invalid);
            assertFieldRejected("items", "elixir_mp_small", "/useEffect", "flatAmount", invalid);
        }
        for (String invalid : new String[] {null, "null", "-0.1", "1e400", "\"1.2\"", "true"}) {
            assertFieldRejected("skills", "skill_sword_qi", "", "damageMultiplier", invalid);
            assertFieldRejected("monsters", "monster_demon_wolf", "/skills/0", "damageMultiplier", invalid);
        }
        for (String invalid : List.of("null", "0", "-1", "1.5", "2147483648", "\"2\"")) {
            assertFieldRejected("monsters", "monster_spirit_deer", "/skills/0", "durationRounds", invalid);
        }
    }

    @Test
    void monsterRewardsRequireOrderedNonnegativeLongPairs() throws IOException {
        for (String field : List.of("expRange", "spiritStonesRange")) {
            for (String invalid : new String[] {null, "null", "{}", "1", "[]", "[1]", "[1,2,3]", "[-1,2]",
                    "[0,1.5]", "[0.0,1]", "[0,\"1\"]", "[0,true]", "[0,null]", "[0,9223372036854775808]", "[2,1]"}) {
                assertFieldRejected("monsters", "monster_demon_wolf", "/rewards", field, invalid);
            }
        }
    }

    @Test
    void dropQuantitiesRequireOrderedPositiveIntPairs() throws IOException {
        for (String invalid : new String[] {null, "null", "{}", "1", "[]", "[1]", "[1,2,3]", "[0,1]", "[-1,1]",
                "[1,1.5]", "[1.0,2]", "[1,\"2\"]", "[1,true]", "[1,null]", "[1,2147483648]", "[2,1]"}) {
            assertFieldRejected("monsters", "monster_demon_wolf", "/drops/0", "quantityRange", invalid);
        }
    }

    @Test
    void validBattleBoundariesAndDefaultMonsterShieldDurationCanBePublished() throws IOException {
        ArrayNode skills = read("skills");
        row(skills, "skill_sword_qi").put("mpCost", Integer.MAX_VALUE).put("cooldown", 0);
        ((ObjectNode) row(skills, "skill_qi_shield").path("effect"))
                .put("shieldMaxHpRatio", 0).put("damageReduction", 1).put("durationRounds", Integer.MAX_VALUE);
        ((ObjectNode) row(skills, "skill_talisman_heal").path("effect")).put("maxHpRatio", 1);
        replace("skills", skills);
        ArrayNode items = read("items");
        row(items, "elixir_hp_small").put("combatUseLimit", Integer.MAX_VALUE).put("combatCooldown", 0);
        ((ObjectNode) row(items, "elixir_hp_small").path("useEffect")).put("flatAmount", 0).put("maxHpRatio", 0);
        ((ObjectNode) row(items, "elixir_mp_small").path("useEffect"))
                .put("flatAmount", Integer.MAX_VALUE).put("maxMpRatio", 1);
        ((ObjectNode) row(items, "elixir_minor_tonic").path("useEffect")).put("value", 1).put("durationRounds", 1);
        replace("items", items);
        ArrayNode monsters = read("monsters");
        ObjectNode wolf = row(monsters, "monster_demon_wolf");
        ((ObjectNode) wolf.path("rewards")).set("expRange", mapper.createArrayNode().add(0).add(Long.MAX_VALUE));
        ((ObjectNode) wolf.path("rewards")).set("spiritStonesRange", mapper.createArrayNode().add(Long.MAX_VALUE).add(Long.MAX_VALUE));
        ObjectNode drop = (ObjectNode) wolf.path("drops").get(0);
        drop.put("chance", 0).set("quantityRange", mapper.createArrayNode().add(1).add(Integer.MAX_VALUE));
        ((ObjectNode) wolf.path("drops").get(1)).put("chance", 1);
        ((ObjectNode) row(monsters, "monster_spirit_deer").path("skills").get(0)).remove("durationRounds");
        replace("monsters", monsters);

        Object previousVersion = registry.bundle().get("versionHash");
        assertThat(registry.reload()).isNotEqualTo(previousVersion);
        assertThat(registry.require("monsters", "monster_demon_wolf").at("/rewards/expRange/1").longValue())
                .isEqualTo(Long.MAX_VALUE);
        assertThat(registry.reload()).isEqualTo(registry.bundle().get("versionHash"));
    }

    @Test
    void nonBattleCultivationAndBreakthroughEffectsDoNotRequireBattleFields() throws IOException {
        ArrayNode skills = read("skills");
        row(skills, "cult_azure_cloud").remove("effect");
        replace("skills", skills);
        ArrayNode items = read("items");
        row(items, "elixir_breakthrough").remove(List.of("combatUseLimit", "combatCooldown"));
        replace("items", items);

        registry.reload();
        assertThat(registry.require("skills", "cult_basic_breath").at("/effect/type").asText()).isEqualTo("PASSIVE");
        assertThat(registry.require("skills", "cult_azure_cloud").has("effect")).isFalse();
        assertThat(registry.require("items", "elixir_breakthrough").at("/useEffect/type").asText())
                .isEqualTo("BREAKTHROUGH_RATE_BONUS");
    }

    @Test
    void battleValidationFailurePublishesNothingAndCorrectedReloadPublishesAllChanges() throws IOException {
        Map<String, Object> previous = registry.bundle();
        GameDataRegistry.ReadView pinned = registry.readView();
        ArrayNode skills = read("skills");
        row(skills, "skill_sword_qi").put("mpCost", 0);
        replace("skills", skills);
        ArrayNode monsters = read("monsters");
        ObjectNode drop = (ObjectNode) row(monsters, "monster_spirit_deer").path("drops").get(0);
        drop.putArray("quantityRange").add(2).add(1);
        replace("monsters", monsters);

        assertThatThrownBy(registry::reload).isInstanceOf(IllegalStateException.class).hasMessageContaining("quantityRange");
        assertThat(registry.bundle()).isEqualTo(previous);
        assertThat(pinned.bundle()).isEqualTo(previous);

        drop.putArray("quantityRange").add(2).add(2);
        replace("monsters", monsters);
        assertThat(registry.reload()).isNotEqualTo(previous.get("versionHash"));
        assertThat(registry.require("skills", "skill_sword_qi").path("mpCost").intValue()).isZero();
        assertThat(registry.require("monsters", "monster_spirit_deer").at("/drops/0/quantityRange/0").intValue()).isEqualTo(2);
        assertThat(pinned.bundle()).isEqualTo(previous);
    }

    private static void assertLocalAsset(Path root, JsonNode entry, String pointer) {
        String path = entry.at(pointer).asText();
        assertThat(Files.isRegularFile(root.resolve(path))).as("%s %s", entry.path("code").asText(), path).isTrue();
    }

    private void assertFieldRejected(String collection, String code, String path, String field, String invalidJson)
            throws IOException {
        String location = "classpath:game-data/" + collection + ".json";
        byte[] original = files.get(location);
        Map<String, Object> previous = registry.bundle();
        ArrayNode rows = read(collection);
        ObjectNode target = (ObjectNode) row(rows, code).at(path);
        if (invalidJson == null) target.remove(field);
        else target.set(field, mapper.readTree(invalidJson));
        replace(collection, rows);
        try {
            assertThatThrownBy(registry::reload).as("%s/%s%s/%s = %s", collection, code, path, field, invalidJson)
                    .isInstanceOf(IllegalStateException.class).hasMessageStartingWith("游戏配置校验失败：");
            assertThat(registry.bundle()).isEqualTo(previous);
        } finally {
            files.put(location, original);
        }
    }

    private ObjectNode row(ArrayNode rows, String code) {
        for (JsonNode row : rows) {
            if (code.equals(row.path("code").asText())) return (ObjectNode) row;
        }
        throw new AssertionError("Missing fixture " + code);
    }

    private ArrayNode read(String collection) throws IOException {
        return (ArrayNode) mapper.readTree(files.get("classpath:game-data/" + collection + ".json"));
    }

    private void replace(String collection, JsonNode data) throws IOException {
        files.put("classpath:game-data/" + collection + ".json", mapper.writeValueAsBytes(data));
    }
}
