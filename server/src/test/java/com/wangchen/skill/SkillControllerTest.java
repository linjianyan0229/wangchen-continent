package com.wangchen.skill;

import com.wangchen.common.GlobalExceptionHandler;
import com.wangchen.player.PlayerService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class SkillControllerTest {
    private final SkillService skills = mock(SkillService.class);
    private final PlayerService players = mock(PlayerService.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new SkillController(skills, players))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void listsOnlyCurrentPlayersSkillsThroughExistingAuthenticatedSnapshot() throws Exception {
        when(players.me()).thenReturn(Map.of("skills", List.of(Map.of("skillCode", "cult_basic_breath"))));
        for (String path : List.of("/api/skills", "/api/skill")) {
            mvc.perform(get(path)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[0].skillCode").value("cult_basic_breath"));
        }
        verifyNoInteractions(skills);
    }

    @Test
    void mainAliasesReturnOnlyMessageAndDoNotFetchFullSnapshot() throws Exception {
        when(skills.switchMain("cult_azure_cloud")).thenReturn(Map.of("message", "已切换"));
        for (String path : List.of("/api/skills/main", "/api/skill/main")) {
            mvc.perform(post(path).contentType("application/json").content("""
                            {"skillCode":"cult_azure_cloud"}
                            """))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.message").value("已切换"));
        }
        verifyNoInteractions(players);
    }

    @Test
    void slotAliasesAcceptIntegralSlotAndExplicitNull() throws Exception {
        when(skills.equipSlot("skill_sword_qi", 4)).thenReturn(Map.of("message", "已装配"));
        when(skills.equipSlot("skill_sword_qi", null)).thenReturn(Map.of("message", "已卸下"));
        for (String path : List.of("/api/skills/equip-slot", "/api/skill/slot")) {
            mvc.perform(post(path).contentType("application/json").content("""
                            {"skillCode":"skill_sword_qi","slot":4}
                            """))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.message").value("已装配"));
            mvc.perform(post(path).contentType("application/json").content("""
                            {"skillCode":"skill_sword_qi","slot":null}
                            """))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.message").value("已卸下"));
        }
    }

    @Test
    void malformedBodyAndNonIntegerSlotsCannotReachService() throws Exception {
        String quotedOne = String.valueOf((char) 34) + "1" + (char) 34;
        for (String slot : List.of("1.5", "1.0", quotedOne, "true", "[]", "{}", "2147483648")) {
            mvc.perform(post("/api/skills/equip-slot").contentType("application/json").content("""
                            {"skillCode":"skill_sword_qi","slot":%s}
                            """.formatted(slot)))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(post("/api/skill/main")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/skill/slot").contentType("application/json").content("null"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(skills, players);
    }

    @Test
    void noBooklessLearningOrUndefinedPaidUpgradeEndpointExists() throws Exception {
        mvc.perform(post("/api/skills/learn").contentType("application/json").content("{}"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/skills/upgrade").contentType("application/json").content("{}"))
                .andExpect(status().isNotFound());
        verifyNoInteractions(skills, players);
    }
}
