package com.wangchen.ranking;

import com.wangchen.common.GlobalExceptionHandler;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class RankingControllerTest {
    private final RankingService service = mock(RankingService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new RankingController(service))
            .setControllerAdvice(new GlobalExceptionHandler()).build();

    @Test
    void defaultLimitAndTypedResponseMatchContract() throws Exception {
        var mine = new RankingEntry(101, 42, "青云", "actor_cultivator_cyan", "LIANQI_1", "炼气初期",
                1, 10, "散修", "无门无派", 10, "修为");
        when(service.ranking("REALM", 50)).thenReturn(new RankingResponse(Instant.parse("2026-12-11T00:00:00Z"),
                "REALM", 101, mine, List.of()));
        mvc.perform(get("/api/ranking"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.updatedAt").exists())
                .andExpect(jsonPath("$.data.totalPlayers").value(101))
                .andExpect(jsonPath("$.data.myRank.rank").value(101))
                .andExpect(jsonPath("$.data.myRank.realmName").value("炼气初期"))
                .andExpect(jsonPath("$.data.myRank.sectTitle").value("无门无派"))
                .andExpect(jsonPath("$.data.entries").isArray());
        verify(service).ranking("REALM", 50);
    }

    @Test
    void explicitLimitIsPassedThroughAndMalformedLimitIsRejected() throws Exception {
        mvc.perform(get("/api/ranking").param("limit", "100")).andExpect(status().isOk());
        verify(service).ranking("REALM", 100);
        clearInvocations(service);
        mvc.perform(get("/api/ranking").param("limit", "1.5")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/ranking").param("limit", "2147483648")).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }
}
