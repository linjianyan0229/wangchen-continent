package com.wangchen.alchemy;

import static com.wangchen.alchemy.AlchemyRank.*;

import static org.assertj.core.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import com.wangchen.gamedata.GameDataRegistry;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

class AlchemyRankTest {
    @Test
    void newRecipesUseThreeDistinctIngredientsAvailableByTheirRealm() throws Exception {
        var json = new ObjectMapper();
        var registry = new GameDataRegistry(json, new DefaultResourceLoader());
        registry.initialize();
        var view = registry.readView();
        var catalog = new AlchemyCatalog(json, registry);
        assertThat(catalog.recipes()).hasSize(142);
        var earliest = new HashMap<String, Integer>();
        var gathered = new HashMap<String, Set<String>>();
        for (var event : view.collection("events")) {
            var region = event.path("regionCode").asText();
            int order = Math.max(event.path("minRealmOrder").asInt(),
                    view.require("regions", region).path("requiredRealmOrder").asInt());
            if ("GATHER".equals(event.path("type").asText())) {
                for (var row : event.at("/rewards/items")) {
                    String code = row.path("itemCode").asText();
                    gathered.computeIfAbsent(code, k -> new HashSet<>()).add(region);
                    earliest.merge(code, order, Math::min);
                }
            }
            if (event.has("monsterCode")) {
                for (var row : view.require("monsters", event.path("monsterCode").asText()).path("drops"))
                    earliest.merge(row.path("itemCode").asText(), order, Math::min);
            }
        }
        for (var boss : view.collection("bosses")) {
            int order = view.require("regions", boss.path("regionCode").asText()).path("requiredRealmOrder").asInt();
            for (var row : boss.at("/rewards/drops")) earliest.merge(row.path("itemCode").asText(), order, Math::min);
        }
        assertThat(gathered).containsEntry("mat_jade_marrow", Set.of("mist_bamboo", "crimson_ridge"))
                .containsEntry("mat_frost_lotus", Set.of("crimson_ridge", "thunder_abyss"))
                .containsEntry("mat_phoenix_feather", Set.of("void_star_sea", "nine_heavens_ruin"))
                .containsEntry("mat_immortal_jade", Set.of("nine_heavens_ruin"));
        for (String suffix : List.of("hp_large", "mp_large", "hp_supreme", "mp_supreme", "battle_shield",
                "thunder_ward_plus", "battle_fury", "perm_yuanying", "dual_small", "battle_atk_mid",
                "dual_medium", "battle_def_mid", "battle_spd_high", "perm_huashen", "dual_supreme",
                "revive_supreme", "thunder_ward_master", "breakthrough_supreme", "saint_incense", "saint_all_stat")) {
            var r = catalog.recipe("recipe_" + suffix);
            assertThat(r.outputItemCode()).isEqualTo("elixir_" + suffix);
            assertThat(r.requiredAlchemyRank()).as(r.code()).isEqualTo(switch (suffix) {
                case "dual_small", "battle_atk_mid" -> JUNIOR_ALCHEMIST;
                case "hp_supreme", "mp_supreme", "battle_spd_high", "perm_huashen" -> SENIOR_ALCHEMIST;
                case "dual_supreme", "revive_supreme", "thunder_ward_master" -> MASTER_ALCHEMIST;
                case "breakthrough_supreme", "saint_incense", "saint_all_stat" -> GRANDMASTER_ALCHEMIST;
                default -> INTERMEDIATE_ALCHEMIST;
            });
            assertThat(r.materials()).hasSize(3).extracting(AlchemyCatalog.AlchemyMaterial::itemCode)
                    .doesNotHaveDuplicates();
            for (var material : r.materials()) assertThat(earliest.get(material.itemCode()))
                    .as(material.itemCode()).isLessThanOrEqualTo(r.requiredRealmOrder());
        }
    }

    @Test
    void recipeRanksMatchDistributionAndCertificationRealms() throws Exception {
        var json = new ObjectMapper();
        var registry = new GameDataRegistry(json, new DefaultResourceLoader());
        registry.initialize();
        var recipes = new AlchemyCatalog(json, registry).recipes();
        assertThat(recipes).hasSize(142).allSatisfy(r ->
                assertThat(r.requiredRealmOrder()).as(r.code()).isGreaterThanOrEqualTo(r.requiredAlchemyRank().realm));
        assertThat(recipes).filteredOn(r -> r.requiredAlchemyRank() == JUNIOR_ALCHEMIST).hasSize(34);
        assertThat(recipes).filteredOn(r -> r.requiredAlchemyRank() == MASTER_ALCHEMIST).hasSize(24);
        assertThat(recipes).filteredOn(r -> r.requiredAlchemyRank() == GRANDMASTER_ALCHEMIST).hasSize(28);
        var elixirs = new HashSet<String>();
        for (var item : registry.readView().collection("items")) {
            if (item.path("category").asText().equals("ELIXIR")) elixirs.add(item.path("code").asText());
        }
        // These two v1.0 breakthrough pills come from raid and solo dungeon rewards.
        assertThat(elixirs).contains("elixir_dujie_ascend", "elixir_feisheng_supreme");
        elixirs.removeAll(java.util.Set.of("elixir_dujie_ascend", "elixir_feisheng_supreme"));
        assertThat(recipes).extracting(AlchemyCatalog.Recipe::outputItemCode).containsExactlyInAnyOrderElementsOf(elixirs);
        assertThat(recipes).filteredOn(r -> r.requiredAlchemyRank() == INTERMEDIATE_ALCHEMIST).hasSize(33)
                .extracting(AlchemyCatalog.Recipe::code)
                .contains("recipe_yuanying", "recipe_perm_spd", "recipe_revive_dew");
        assertThat(recipes).filteredOn(r -> r.requiredAlchemyRank() == SENIOR_ALCHEMIST).hasSize(23)
                .extracting(AlchemyCatalog.Recipe::code)
                .contains("recipe_huashen", "recipe_dujie");
    }

    @Test
    void examsRequirePreviousCertificateAndRealm() {
        assertThatThrownBy(() -> NONE.exam(SENIOR_ALCHEMIST.name(), 13))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> JUNIOR_ALCHEMIST.exam(null, 4))
                .isInstanceOf(BusinessException.class);
        assertThat(JUNIOR_ALCHEMIST.exam(null, 5)).isEqualTo(INTERMEDIATE_ALCHEMIST);
        assertThatThrownBy(() -> INTERMEDIATE_ALCHEMIST.exam(null, 9))
                .isInstanceOf(BusinessException.class);
        assertThat(INTERMEDIATE_ALCHEMIST.exam(null, 10)).isEqualTo(SENIOR_ALCHEMIST);
        assertThatThrownBy(() -> SENIOR_ALCHEMIST.exam(null, 11)).hasMessageContaining("境界不足");
        assertThatThrownBy(() -> SENIOR_ALCHEMIST.exam(GRANDMASTER_ALCHEMIST.name(), 14)).hasMessageContaining("依次");
        assertThat(SENIOR_ALCHEMIST.exam(null, 12)).isEqualTo(MASTER_ALCHEMIST);
        assertThatThrownBy(() -> MASTER_ALCHEMIST.exam(null, 13)).hasMessageContaining("境界不足");
        assertThat(MASTER_ALCHEMIST.exam(null, 14)).isEqualTo(GRANDMASTER_ALCHEMIST);
        assertThat(GRANDMASTER_ALCHEMIST.next()).isNull();
        assertThatThrownBy(() -> GRANDMASTER_ALCHEMIST.exam(null, 15)).hasMessage("已是丹圣");
    }

    @Test
    void samplesBothSectionsAndAppliesOnlyHighestCertificate() throws Exception {
        var json = new ObjectMapper();
        var registry = new GameDataRegistry(json, new DefaultResourceLoader());
        registry.initialize();
        var catalog = new AlchemyCatalog(json, registry);
        var bank =
                json.readValue(
                        getClass().getResourceAsStream("/game-data/alchemy_exam.json"),
                        AlchemyCatalog.Bank.class);
        for (var rank : List.of(INTERMEDIATE_ALCHEMIST, SENIOR_ALCHEMIST, MASTER_ALCHEMIST, GRANDMASTER_ALCHEMIST)) {
            var paper = catalog.draw(rank);
            assertThat(paper).hasSize(10).extracting(AlchemyCatalog.Question::question).doesNotHaveDuplicates();
            for (var section : bank.sections(rank)) {
                assertThat(section).hasSize(15);
                var solutions = new HashMap<String, String>();
                for (var source : section) {
                    solutions.put(source.question(), source.options().get(source.answerIndex()));
                }
                assertThat(paper)
                        .filteredOn(q -> q.options().get(q.answerIndex()).equals(solutions.get(q.question())))
                        .hasSize(5);
            }
        }
        var tea =
                AlchemyService.preview(
                        catalog.recipe("recipe_raid_immortal_tea"), 2, INTERMEDIATE_ALCHEMIST);
        assertThat(tea.spiritStones()).isEqualTo(306);
        assertThat(tea.effectiveSuccessPercent()).isEqualTo(77);
        assertThat(tea.effectiveCritPercent()).isEqualTo(14);
        var pill = catalog.recipe("recipe_chaos_all_stat");
        assertThat(AlchemyService.preview(pill, 5, INTERMEDIATE_ALCHEMIST).unlocked()).isFalse();
        var preview = AlchemyService.preview(pill, 5, SENIOR_ALCHEMIST);
        assertThat(preview.spiritStones()).isEqualTo(510);
        assertThat(preview.effectiveSuccessPercent()).isEqualTo(80);
        assertThat(preview.effectiveCritPercent()).isEqualTo(16);
        assertThat(SENIOR_ALCHEMIST.chance(90, 5)).isEqualTo(98);
        assertThat(SENIOR_ALCHEMIST.fee(1)).isOne();
        assertThat(GRANDMASTER_ALCHEMIST.critical(90)).isEqualTo(100);
        assertThat(GRANDMASTER_ALCHEMIST.chance(80, 5)).isEqualTo(98);
        assertPreview(catalog, "recipe_dual_supreme", MASTER_ALCHEMIST, 326, 92, 22);
        assertPreview(catalog, "recipe_breakthrough_supreme", GRANDMASTER_ALCHEMIST, 1080, 80, 22);
        assertPreview(catalog, "recipe_saint_all_stat", GRANDMASTER_ALCHEMIST, 840, 84, 22);
    }

    private void assertPreview(AlchemyCatalog catalog, String code, AlchemyRank rank, int cost, int success, int crit) {
        var preview = AlchemyService.preview(catalog.recipe(code), 5, rank);
        assertThat(preview.unlocked()).isTrue();
        assertThat(preview.spiritStones()).isEqualTo(cost);
        assertThat(preview.effectiveSuccessPercent()).isEqualTo(success);
        assertThat(preview.effectiveCritPercent()).isEqualTo(crit);
    }
}
