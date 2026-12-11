package com.wangchen.gm;

import com.wangchen.common.BusinessException;
import com.wangchen.common.GlobalExceptionHandler;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Standalone MVC verifies routing and rejects lossy JSON coercion without a running service. */
class GmControllerTest {
    private final GmService service = mock(GmService.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new GmController(service))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void grantReturnsOnlyMessageAndPlayerIdInsideStandardEnvelope() throws Exception {
        when(service.grant(any())).thenReturn(Map.of("message", "发放成功", "playerId", 42L));
        mvc.perform(post("/api/gm/grant").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"playerId\":42,\"exp\":100,\"spiritStones\":20,\"stamina\":5,\"itemCode\":\"elixir_hp_small\",\"quantity\":2}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.playerId").value(42))
                .andExpect(jsonPath("$.data.message").value("发放成功"))
                .andExpect(jsonPath("$.data.exp").doesNotExist());
        verify(service).grant(new GmGrantRequest(42, 100L, 20L, 5, "elixir_hp_small", 2));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/gm/reload-data", "/api/gm/reload"})
    void bothReloadPathsReturnThePublishedVersion(String path) throws Exception {
        when(service.reload()).thenReturn(Map.of("versionHash", "a".repeat(64)));
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.versionHash").value("a".repeat(64)));
        verify(service).reload();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}", "null", "[]", "{\"playerId\":null,\"exp\":1}",
            "{\"playerId\":42.5,\"exp\":1}", "{\"playerId\":\"42\",\"exp\":1}",
            "{\"playerId\":42,\"exp\":1.5}", "{\"playerId\":42,\"exp\":\"1\"}",
            "{\"playerId\":42,\"spiritStones\":1.5}", "{\"playerId\":42,\"stamina\":1.5}",
            "{\"playerId\":42,\"quantity\":1.5}", "{\"playerId\":42,\"quantity\":2147483648}",
            "{\"playerId\":42,\"exp\":9223372036854775808}",
            "{\"playerId\":42,\"exp\":null}", "{\"playerId\":42,\"exp\":true}",
            "{\"playerId\":42,\"itemCode\":null}", "{\"playerId\":42,\"itemCode\":7}",
            "{\"playerId\":42,\"exp\":1,\"role\":\"GM\"}"
    })
    void malformedNumbersAndIdentifiersAreRejectedBeforeService(String body) throws Exception {
        mvc.perform(post("/api/gm/grant").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(40000));
        verifyNoInteractions(service);
    }

    @Test
    void grantRequiresRequestBody() throws Exception {
        mvc.perform(post("/api/gm/grant"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void playerSectAcceptsResetAndReturnsUpdatedDisplayFields() throws Exception {
        when(service.playerSect(any())).thenReturn(Map.of("playerId", 42L, "sectName", "散修", "sectTitle", "无门无派"));
        mvc.perform(post("/api/gm/player-sect").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"playerId\":42,\"sectName\":\"\",\"sectTitle\":null}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.sectName").value("散修"));
        verify(service).playerSect(new GmPlayerSectRequest(42, "", null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "[]", "null", "{\"playerId\":42.5}", "{\"playerId\":\"42\"}",
            "{\"playerId\":42,\"sectName\":1}", "{\"playerId\":42,\"sectTitle\":false}",
            "{\"playerId\":42,\"role\":\"GM\"}"})
    void playerSectRejectsJsonCoercionAndUnknownFields(String body) throws Exception {
        mvc.perform(post("/api/gm/player-sect").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void permissionsAndConflictsKeepCorrectHttpStatuses() throws Exception {
        when(service.grant(any())).thenThrow(new BusinessException(403, "仅 GM 可执行此操作"));
        mvc.perform(post("/api/gm/grant").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"playerId\":42,\"exp\":1}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.data").isEmpty());
        doThrow(new BusinessException(409, "资源数值超出上限")).when(service).grant(any());
        mvc.perform(post("/api/gm/grant").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"playerId\":42,\"exp\":1}"))
                .andExpect(status().isConflict());
    }
}
