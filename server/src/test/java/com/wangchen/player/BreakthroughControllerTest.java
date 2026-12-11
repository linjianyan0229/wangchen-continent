package com.wangchen.player;

import com.wangchen.common.GlobalExceptionHandler;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class BreakthroughControllerTest {
    private final BreakthroughService service = mock(BreakthroughService.class);
    private MockMvc mvc;
    @BeforeEach void setup() {
        mvc = MockMvcBuilders.standaloneSetup(new BreakthroughController(service))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }
    @Test void malformedPillCountsCannotReachTheService() throws Exception {
        for (String value : new String[] {"0.5", "1.0", "true", "[]", "{}", "2147483648"}) {
            mvc.perform(post("/api/player/breakthrough").contentType("application/json")
                    .content("{\"pillCount\":" + value + "}"))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(post("/api/player/breakthrough").contentType("application/json").content("null"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }
    @Test void omittedPillsMeansZeroAndPreviewReturnsTheContract() throws Exception {
        when(service.breakthrough(0)).thenReturn(Map.of("success",true));
        when(service.preview()).thenReturn(Map.of("ready",true,"pillsOwned",1));
        mvc.perform(post("/api/player/breakthrough").contentType("application/json").content("{}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.success").value(true));
        mvc.perform(get("/api/player/breakthrough-preview"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.ready").value(true));
    }
}
