package com.wangchen.explore;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExploreEventSelectionTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void weightedBoundariesExcludeCombatWrongRegionAndHighRealmEvents() throws Exception {
        JsonNode events = mapper.readTree("""
                [
                  {"code":"gather","regionCode":"wild","type":"GATHER","weight":2},
                  {"code":"combat","regionCode":"wild","type":"COMBAT","weight":100},
                  {"code":"lore","regionCode":"wild","type":"LORE","weight":3},
                  {"code":"locked","regionCode":"wild","type":"CHOICE","weight":50,"minRealmOrder":3},
                  {"code":"other","regionCode":"other","type":"CHOICE","weight":50},
                  {"code":"zero","regionCode":"wild","type":"LORE","weight":0},
                  {"code":"choice","regionCode":"wild","type":"CHOICE","weight":1}
                ]
                """);
        String[] expected = {"gather", "gather", "lore", "lore", "lore", "choice"};
        for (int ticket = 0; ticket < expected.length; ticket++) {
            final int value = ticket;
            JsonNode event = ExploreService.selectEvent(events, "wild", 1, bound -> {
                assertThat(bound).isEqualTo(6);
                return value;
            });
            assertThat(event.path("code").asText()).isEqualTo(expected[ticket]);
        }
    }

    @Test
    void frozenValleyUnlocksTheBearWithoutChangingEventWeights() throws Exception {
        var events = mapper.readTree(getClass().getResourceAsStream("/game-data/events.json"));
        for (int realm : new int[]{15, 16}) {
            var counts = new java.util.HashMap<String, Integer>();
            for (int ticket = 0; ticket < 100; ticket++) {
                int draw = ticket;
                var event = ExploreService.selectEvent(events, "frost_mirror_valley", realm, bound -> {
                    assertThat(bound).isEqualTo(100);
                    return draw;
                }, true);
                String outcome = event.path("monsterCode").asText(event.path("type").asText());
                counts.merge(outcome, 1, Integer::sum);
                if ("monster_frost_bear".equals(outcome)) assertThat(event.path("text").asText()).contains("玄冰巨熊");
            }
            assertThat(counts).containsEntry("GATHER", 32).containsEntry("CHOICE", 22)
                    .containsEntry("monster_frost_spirit", realm == 15 ? 46 : 23);
            assertThat(counts.getOrDefault("monster_frost_bear", 0)).isEqualTo(realm == 15 ? 0 : 23);
        }
    }

    @Test
    void combatOnlyPoolHasAnExplicitBusinessError() throws Exception {
        JsonNode events = mapper.readTree("""
                [{"regionCode":"wild","type":"COMBAT","weight":10}]
                """);
        assertThatThrownBy(() -> ExploreService.selectEvent(events, "wild", 1, bound -> 0))
                .isInstanceOf(BusinessException.class).hasMessageContaining("未消耗精力");
    }
}
