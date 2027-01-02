package com.wangchen.idle;

import com.wangchen.common.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.Instant;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Standalone MVC verifies JSON contracts without starting the main service. */
class IdleControllerTest {
    private final IdleService service = mock(IdleService.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new IdleController(service))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void settleAcceptsNoBodyAndReturnsBalancesAndRewards() throws Exception {
        when(service.settle()).thenReturn(result());
        mvc.perform(post("/api/idle/settle"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.exp").value(130))
                .andExpect(jsonPath("$.data.spiritStones").value(35))
                .andExpect(jsonPath("$.data.idleRegionCode").value("mist_bamboo"))
                .andExpect(jsonPath("$.data.idleSettledAt").exists())
                .andExpect(jsonPath("$.data.idleExpRemainder").value(0.284))
                .andExpect(jsonPath("$.data.idleStonesRemainder").value(0.510))
                .andExpect(jsonPath("$.data.rewards.exp").value(120))
                .andExpect(jsonPath("$.data.rewards.spiritStones").value(15))
                .andExpect(jsonPath("$.data.stamina").value(42))
                .andExpect(jsonPath("$.data.staminaUpdatedAt").exists());
    }

    @Test
    void switchAcceptsRegionCodeAndReturnsSameContract() throws Exception {
        when(service.switchRegion("mist_bamboo")).thenReturn(result());
        mvc.perform(post("/api/idle/switch-region").contentType("application/json")
                        .content("{\"regionCode\":\"mist_bamboo\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.idleRegionCode").value("mist_bamboo"))
                .andExpect(jsonPath("$.data.settledRegionCode").value("wild_bluestone"))
                .andExpect(jsonPath("$.data.rewards.exp").value(120))
                .andExpect(jsonPath("$.data.idleExpPerSec").value(0.19))
                .andExpect(jsonPath("$.data.maxOfflineSeconds").value(43_200));
        verify(service).switchRegion("mist_bamboo");
    }

    @Test
    void switchRejectsMissingBody() throws Exception {
        mvc.perform(post("/api/idle/switch-region"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000));
    }

    private static IdleResult result() {
        Instant now = Instant.parse("2026-12-10T12:00:00Z");
        return new IdleResult(42, 130, 35, "mist_bamboo", now, 42, 100, now.minusSeconds(2),
                "wild_bluestone", 1_000, 43_200, new BigDecimal("0.19"),
                new BigDecimal("0.022"), new BigDecimal("0.284"), new BigDecimal("0.510"),
                new IdleResult.Rewards(120, 15));
    }
}
