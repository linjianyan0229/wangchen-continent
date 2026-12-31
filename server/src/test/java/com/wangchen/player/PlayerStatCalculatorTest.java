package com.wangchen.player;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.skill.CultivationEffects;
import org.springframework.core.io.DefaultResourceLoader;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PlayerStatCalculatorTest {
    @Test
    void spiritTraitsRoundOnceAndOnlyChangeMatchingAttributes() {
        assertThat(PlayerStatCalculator.rootStat("METAL", "atk", 14)).isEqualTo(15);
        assertThat(PlayerStatCalculator.rootStat("WATER", "maxMp", 80)).isEqualTo(86);
        assertThat(PlayerStatCalculator.rootStat("EARTH", "def", 25)).isEqualTo(27);
        assertThat(PlayerStatCalculator.rootStat("WIND", "spd", 12)).isEqualTo(14);
        assertThat(PlayerStatCalculator.rootStat("WIND", "spd", 0)).isZero();
        assertThat(PlayerStatCalculator.rootStat("WIND", "spd", 41)).isEqualTo(43);
        assertThat(PlayerStatCalculator.rootStat("WIND", "spd", 42)).isEqualTo(45);
        assertThat(PlayerStatCalculator.rootStat("WIND", "spd", 48)).isEqualTo(51);
        assertThat(PlayerStatCalculator.rootStat("WIND", "spd", 86)).isEqualTo(91);
        assertThat(PlayerStatCalculator.rootStat("WIND", "spd", 112)).isEqualTo(119);
        assertThat(PlayerStatCalculator.rootStat("WIND", "atk", 12)).isEqualTo(12);
    }

    @Test
    void mainLevelScalesAllFiveFlatStatsBeforeRoot() {
        var json = new ObjectMapper();
        var registry = new GameDataRegistry(json, new DefaultResourceLoader());
        registry.initialize();
        var jdbc = mock(JdbcTemplate.class);
        var calculator = new PlayerStatCalculator(jdbc, registry, json);
        int[][] expected = {{640,440,69,53,26}, {682,469,73,57,27},
                            {723,498,78,60,28}, {765,526,82,64,29}};
        for (int level = 1; level <= 4; level++) {
            when(jdbc.query(contains("FROM player_skills"), org.mockito.ArgumentMatchers.<RowMapper<CultivationEffects.Main>>any(), eq(1L)))
                    .thenReturn(List.of(new CultivationEffects.Main("cult_immortal_ascension", level)));
            var s = calculator.calculate(1L, "LIANQI_1");
            assertThat(new int[]{s.maxHp(), s.maxMp(), s.atk(), s.def(), s.spd()}).containsExactly(expected[level - 1]);
        }
    }

    @Test
    void reloadingBetweenRealmAndEquipmentReadsCannotMixTwoConfigurationVersions() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        Map<String, byte[]> files = new LinkedHashMap<>();
        for (String collection : List.of("realms", "regions", "skills", "items", "monsters", "events", "npcs",
                "story_lines", "bosses", "sets", "solo_dungeons"))
            try (var input = new ClassPathResource("game-data/" + collection + ".json").getInputStream()) {
                files.put("classpath:game-data/" + collection + ".json", input.readAllBytes());
            }
        ResourceLoader resources = mock(ResourceLoader.class);
        when(resources.getResource(anyString())).thenAnswer(call -> new ByteArrayResource(files.get(call.getArgument(0,String.class))));
        var registry = new GameDataRegistry(mapper,resources); registry.initialize();
        var previous = registry.readView();
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(contains("SELECT item_code, extra_data"), any(RowMapper.class), eq(1L))).thenAnswer(call -> {
            ArrayNode realms = (ArrayNode) mapper.readTree(files.get("classpath:game-data/realms.json"));
            ((ObjectNode) realms.get(0).path("baseStats")).put("atk",19);
            files.put("classpath:game-data/realms.json", mapper.writeValueAsBytes(realms));
            ArrayNode items = (ArrayNode) mapper.readTree(files.get("classpath:game-data/items.json"));
            ((ObjectNode) items.get(3).path("baseStats")).put("atk",0);
            files.put("classpath:game-data/items.json", mapper.writeValueAsBytes(items));
            registry.reload();
            return List.of(Map.of("code","equip_jade_sword","extra","{}"));
        });
        var calculator = new PlayerStatCalculator(jdbc,registry,mapper);
        // Both whole versions yield 19 ATK. A mixed read would incorrectly yield 14.
        assertThat(calculator.calculate(1L,"LIANQI_1").atk()).isEqualTo(19);
        assertThat(previous.require("realms","LIANQI_1").path("baseStats").path("atk").asInt()).isEqualTo(14);
        assertThat(registry.require("realms","LIANQI_1").path("baseStats").path("atk").asInt()).isEqualTo(19);
        ((ObjectNode) previous.require("realms","LIANQI_1")).put("order",999);
        assertThat(previous.require("realms","LIANQI_1").path("order").asInt()).isEqualTo(1);
    }
}
