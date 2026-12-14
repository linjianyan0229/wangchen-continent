package com.wangchen.item;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wangchen.common.BusinessException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.*;

class EquipmentRecycleValueTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void everyRarityHasTheSpecifiedBaseAndEachAffixAddsTenPercentBeforeFlooring() {
        for (var tier : Map.of("COMMON", 15L, "UNCOMMON", 45L, "RARE", 120L,
                "EPIC", 320L, "LEGENDARY", 800L).entrySet()) {
            for (int count = 0; count <= 3; count++) {
                ObjectNode extra = mapper.createObjectNode();
                var affixes = extra.putArray("affixes");
                for (int i = 0; i < count; i++) affixes.addObject().put("code", "affix_" + i);
                assertThat(EquipmentRecycleValue.calculate(config(tier.getKey()), extra))
                        .isEqualTo(tier.getValue() * (10 + count) / 10);
                assertThat(affixes).hasSize(count);
            }
        }
        assertThat(EquipmentRecycleValue.calculate(config("UNCOMMON"), mapper.createObjectNode())).isEqualTo(45);
    }

    @Test
    void configuredPriceTakesPrecedenceAndLargeIntermediateValuesDoNotOverflow() throws Exception {
        ObjectNode config = config("UNCOMMON").put("recycleStones", 101);
        assertThat(EquipmentRecycleValue.calculate(config, mapper.readTree("{\"affixes\":[{},{}]}"))).isEqualTo(121);
        config.put("recycleStones", Long.MAX_VALUE);
        assertThat(EquipmentRecycleValue.calculate(config, mapper.createObjectNode())).isEqualTo(Long.MAX_VALUE);
        assertThatThrownBy(() -> EquipmentRecycleValue.calculate(config, mapper.readTree("{\"affixes\":[{}]}")))
                .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.getCode()).isEqualTo(409));
    }

    @Test
    void invalidPricesRaritiesAndPersistedMetadataFailClosed() throws Exception {
        for (String value : List.of("null", "0", "-1", "1.5", "\"45\"", "9223372036854775808")) {
            ObjectNode config = config("UNCOMMON");
            config.set("recycleStones", mapper.readTree(value));
            assertConflict(config, "{}");
        }
        assertConflict(config("INVALID"), "{}");
        assertConflict(config("COMMON").put("category", "ELIXIR"), "{}");
        for (String extra : List.of("null", "[]", "{\"affixes\":null}", "{\"affixes\":{}}", "{\"affixes\":1}")) {
            assertConflict(config("COMMON"), extra);
        }
    }

    private ObjectNode config(String rarity) {
        return mapper.createObjectNode().put("category", "EQUIP").put("rarity", rarity);
    }

    private void assertConflict(ObjectNode config, String extra) {
        assertThatThrownBy(() -> EquipmentRecycleValue.calculate(config, mapper.readTree(extra)))
                .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.getCode()).isEqualTo(409));
    }
}
