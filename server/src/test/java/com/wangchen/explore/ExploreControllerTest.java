package com.wangchen.explore;

import com.wangchen.common.GlobalExceptionHandler;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ExploreControllerTest {
    private ExploreService service;
    private MockMvc http;

    @BeforeEach
    void setup() {
        service = mock(ExploreService.class);
        http = MockMvcBuilders.standaloneSetup(new ExploreController(service))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void regionsAndStepUseTheCommonEnvelopeAndSupportTheCurrentRegionWithoutABody() throws Exception {
        when(service.regions()).thenReturn(Map.of("battleAvailable", false));
        when(service.step(null)).thenReturn(Map.of("type", "GATHER", "battleAvailable", false));
        when(service.step("wild_bluestone")).thenReturn(Map.of("type", "LORE"));
        http.perform(get("/api/explore/regions")).andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0)).andExpect(jsonPath("$.data.battleAvailable").value(false));
        http.perform(post("/api/explore/step")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.type").value("GATHER"));
        http.perform(post("/api/explore/step").contentType(MediaType.APPLICATION_JSON)
                .content("{\"regionCode\":\"wild_bluestone\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.type").value("LORE"));
    }

    @Test
    void choiceAcceptsChoiceCodeAndTheCodeAlias() throws Exception {
        when(service.choice("event", "help")).thenReturn(Map.of("choiceCode", "help"));
        http.perform(post("/api/explore/choice").contentType(MediaType.APPLICATION_JSON)
                .content("{\"eventCode\":\"event\",\"choiceCode\":\"help\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.choiceCode").value("help"));
        http.perform(post("/api/explore/choice").contentType(MediaType.APPLICATION_JSON)
                .content("{\"eventCode\":\"event\",\"code\":\"leave\"}")).andExpect(status().isOk());
        verify(service).choice("event", "leave");
    }

    @Test
    void nullAndMalformedChoicesHaveBadRequestResponses() throws Exception {
        http.perform(post("/api/explore/choice").contentType(MediaType.APPLICATION_JSON).content("null"))
                .andExpect(status().isBadRequest());
        http.perform(post("/api/explore/choice").contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest());
    }
}
