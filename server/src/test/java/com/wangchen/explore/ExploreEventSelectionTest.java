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
    void combatOnlyPoolHasAnExplicitBusinessError() throws Exception {
        JsonNode events = mapper.readTree("""
                [{"regionCode":"wild","type":"COMBAT","weight":10}]
                """);
        assertThatThrownBy(() -> ExploreService.selectEvent(events, "wild", 1, bound -> 0))
                .isInstanceOf(BusinessException.class).hasMessageContaining("未消耗精力");
    }
}
