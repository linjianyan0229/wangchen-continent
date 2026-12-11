package com.wangchen.item;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wangchen.gamedata.GameDataRegistry;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EquipmentAffixGeneratorTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void everyGeneratedAffixUsesTheConfiguredCodeStatAndInclusiveRange() {
        GameDataRegistry data = new GameDataRegistry(mapper, new DefaultResourceLoader());
        data.initialize();
        Random random = new Random(42);
        EquipmentAffixGenerator generator = new EquipmentAffixGenerator(mapper, random::nextLong);
        for (String code : new String[]{"equip_jade_sword", "equip_bronze_mirror"}) {
            JsonNode config = data.require("items", code);
            Map<String, JsonNode> definitions = new HashMap<>();
            for (JsonNode entry : config.path("affixPool")) definitions.put(entry.path("code").asText(), entry);
            for (int i = 0; i < 500; i++) {
                JsonNode rolled = generator.initialize(config, null).path("affixes");
                assertThat(rolled).hasSize(config.path("affixRollCount").asInt());
                for (JsonNode affix : rolled) {
                    JsonNode definition = definitions.get(affix.path("code").asText());
                    assertThat(definition).isNotNull();
                    assertThat(affix.path("name")).isEqualTo(definition.path("name"));
                    assertThat(affix.path("stat")).isEqualTo(definition.path("stat"));
                    assertThat(affix.path("value").asInt()).isBetween(
                            definition.path("min").asInt(), definition.path("max").asInt());
                    assertThat(affix.size()).isEqualTo(4);
                }
            }
        }
    }

    @Test
    void weightedSelectionAndValueBoundsIncludeBothEndpointsAndAvoidDuplicates() throws Exception {
        JsonNode config = mapper.readTree("""
                {"affixRollCount":2,"affixPool":[
                  {"code":"a","name":"A","stat":"atk","min":2,"max":5,"weight":60},
                  {"code":"b","name":"B","stat":"spd","min":1,"max":3,"weight":40}]}
                """);
        JsonNode first = new EquipmentAffixGenerator(mapper, bound -> 0).initialize(config, null).path("affixes");
        assertThat(first.get(0).path("code").asText()).isEqualTo("a");
        assertThat(first.get(0).path("value").asInt()).isEqualTo(2);
        assertThat(first.get(1).path("code").asText()).isEqualTo("b");
        JsonNode last = new EquipmentAffixGenerator(mapper, bound -> bound - 1).initialize(config, null).path("affixes");
        assertThat(last.get(0).path("code").asText()).isEqualTo("b");
        assertThat(last.get(0).path("value").asInt()).isEqualTo(3);
        assertThat(last.get(1).path("value").asInt()).isEqualTo(5);
    }

    @Test
    void persistedAffixesAndAnExplicitEmptyRollAreStableEvenAfterConfigurationChanges() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        EquipmentAffixGenerator generator = new EquipmentAffixGenerator(mapper, bound -> { calls.incrementAndGet(); return 0; });
        JsonNode config = mapper.readTree("""
                {"affixRollCount":1,"affixPool":[
                  {"code":"a","name":"A","stat":"atk","min":2,"max":5,"weight":1}]}
                """);
        ObjectNode original = mapper.createObjectNode().put("legacyNote", "retained");
        ObjectNode rolled = generator.initialize(config, original);
        assertThat(original.has("affixes")).isFalse();
        assertThat(rolled.path("legacyNote").asText()).isEqualTo("retained");
        for (int i = 0; i < 10; i++) assertThat(generator.initialize(mapper.createObjectNode(), rolled)).isEqualTo(rolled);
        assertThat(calls.get()).isEqualTo(2);
        JsonNode empty = mapper.readTree("{\"affixes\":[]}");
        assertThat(generator.initialize(config, empty)).isEqualTo(empty);
        assertThat(calls.get()).isEqualTo(2);
    }

    @Test
    void invalidRangesStatsAndRandomResultsAreRejected() throws Exception {
        ObjectNode config = (ObjectNode) mapper.readTree("""
                {"affixRollCount":1,"affixPool":[
                  {"code":"a","name":"A","stat":"atk","min":5,"max":2,"weight":1}]}
                """);
        EquipmentAffixGenerator generator = new EquipmentAffixGenerator(mapper, bound -> 0);
        assertThatThrownBy(() -> generator.initialize(config, null)).isInstanceOf(IllegalStateException.class);
        ObjectNode affix = (ObjectNode) config.path("affixPool").get(0);
        affix.put("max", 5).put("stat", "exp");
        assertThatThrownBy(() -> generator.initialize(config, null)).isInstanceOf(IllegalStateException.class);
        affix.put("stat", "atk");
        assertThatThrownBy(() -> new EquipmentAffixGenerator(mapper, bound -> bound).initialize(config, null))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> generator.initialize(config, mapper.readTree("{\"affixes\":null}")))
                .isInstanceOf(IllegalStateException.class);
    }
}
