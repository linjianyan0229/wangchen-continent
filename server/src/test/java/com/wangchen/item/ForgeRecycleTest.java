package com.wangchen.item;

import static org.assertj.core.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

class ForgeRecycleTest {
    @Test
    void refundComesAfterAffixPremium() {
        var json = new ObjectMapper();
        var config = json.createObjectNode().put("category", "EQUIP").put("rarity", "LEGENDARY");
        var extra = json.createObjectNode().put("enhanceLevel", 6);
        extra.putArray("affixes").add(1).add(2);
        assertThat(EquipmentRecycleValue.calculate(config, extra)).isEqualTo(1140);
        assertThat(EquipmentRecycleValue.reforgeStones(config)).isEqualTo(2);
        assertThat(EquipmentRecycleValue.reforgeStones(config.put("rarity", "EPIC"))).isOne();
        assertThat(EquipmentRecycleValue.reforgeStones(config.put("rarity", "RARE"))).isZero();
    }
}
