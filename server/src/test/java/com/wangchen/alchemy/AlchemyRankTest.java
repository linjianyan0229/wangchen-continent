package com.wangchen.alchemy;

import static com.wangchen.alchemy.AlchemyRank.*;

import static org.assertj.core.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import com.wangchen.gamedata.GameDataRegistry;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import java.util.HashMap;

class AlchemyRankTest {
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
        assertThatThrownBy(() -> SENIOR_ALCHEMIST.exam(null, 13))
                .isInstanceOf(BusinessException.class);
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
        for (var rank : new AlchemyRank[] {INTERMEDIATE_ALCHEMIST, SENIOR_ALCHEMIST}) {
            var paper = catalog.draw(rank);
            assertThat(paper).hasSize(10);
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
    }
}
