package com.wangchen.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.data.Offset.offset;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.gamedata.GameDataRegistry;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

class EquipmentEffectsTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final GameDataRegistry data = new GameDataRegistry(mapper, new DefaultResourceLoader());

    private EquipmentEffects wear(String... suffixes) {
        data.initialize();
        return EquipmentEffects.of(Arrays.stream(suffixes).map(s -> data.require("items", "equip_" + s)).toList(),
                code -> data.require("sets", code));
    }

    @Test
    void cumulativeBonusesUseDistinctSlots() {
        var same = wear("dragon_scale_robe", "dragon_cuirass", "phoenix_cloak");
        assertThat(same.statPercent("atk")).isZero();
        var dragon = wear("dragon_cuirass", "dragon_soul_seal", "mountain_halberd");
        assertThat(dragon.statPercent("atk")).isEqualTo(.08);
        assertThat(dragon.raidDamageBonus()).isCloseTo(.18, offset(1e-9));
        var dao = wear("immortal_aegis", "dao_source_crown", "dao_breaker_sword");
        assertThat(dao.statPercent("maxHp")).isEqualTo(.10);
        assertThat(dao.statPercent("spd")).isEqualTo(.06);
        assertThat(dao.tribulationDamageReduction()).isCloseTo(.28, offset(1e-9));
        assertThat(dao.raidDamageBonus()).isEqualTo(.25);
        var turtle = wear("xuanwu_armor", "chaos_bell", "star_jade_ring");
        assertThat(turtle.shields()).hasSize(3);
        assertThat(turtle.shields().getLast().team()).isEqualTo(.05);
        assertThat(turtle.shields().getLast().personal()).isEqualTo(.08);
    }

    @Test
    void thunderCapAppliesToCombinedSources() throws Exception {
        var gear = mapper.readTree("{\"specialEffects\":{\"thunderReduction\":0.3}}");
        var effects = EquipmentEffects.of(List.of(gear, gear.deepCopy()), code -> null);
        assertThat(effects.thunderReduction()).isEqualTo(.5);
    }
}
