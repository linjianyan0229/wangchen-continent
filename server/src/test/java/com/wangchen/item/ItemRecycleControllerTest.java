package com.wangchen.item;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import com.wangchen.common.GlobalExceptionHandler;
import com.wangchen.player.PlayerService;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ItemRecycleControllerTest {
    private final ItemService items = mock(ItemService.class);
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.standaloneSetup(new ItemController(items, mock(PlayerService.class)))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void recycleUsesExistingRouteAndDeduplicatesAndSortsIds() throws Exception {
        when(items.recycle(List.of(2L, 9L))).thenReturn(Map.of("recycledCount", 2,
                "spiritStonesGained", 98L, "spiritStones", 198L, "message", "回收成功"));
        mvc.perform(post("/api/item/recycle").contentType("application/json")
                        .content("{\"itemIds\":[9,2,9]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.recycledCount").value(2))
                .andExpect(jsonPath("$.data.spiritStonesGained").value(98))
                .andExpect(jsonPath("$.data.spiritStones").value(198))
                .andExpect(jsonPath("$.data.message").isString());
        verify(items).recycle(List.of(2L, 9L));
    }

    @Test
    void versionedEndpointRejectsDuplicateIdsBeforeRecycling() throws Exception {
        mvc.perform(post("/api/v1/item/recycle").contentType("application/json")
                .content("{\"itemIds\":[9,2,9]}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(400));
        verifyNoInteractions(items);
        when(items.recycle(List.of(2L, 9L))).thenReturn(Map.of("recycledCount", 2, "spiritStonesGained", 98L));
        mvc.perform(post("/api/v1/item/recycle").contentType("application/json")
                .content("{\"itemIds\":[9,2]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.spiritStonesGained").value(98));
        verify(items).recycle(List.of(2L, 9L));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/item/recycle", "/api/v1/item/recycle"})
    void malformedIdsAreRejectedWithoutCallingService(String endpoint) throws Exception {
        for (String value : List.of("null", "[]", "{}", "1", "[0]", "[-1]", "[null]",
                "[1.5]", "[1.0]", "[true]", "[\"1\"]", "[[]]", "[{}]", "[9223372036854775808]")) {
            mvc.perform(post(endpoint).contentType("application/json")
                    .content("{\"itemIds\":" + value + "}")).andExpect(status().isBadRequest());
        }
        for (String body : List.of("{}", "null", "[]", "")) {
            mvc.perform(post(endpoint).contentType("application/json").content(body))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(items);
    }

    @Test
    void limitAppliesAfterDeduplicationAndAcceptsFiftyAndLongMaxIds() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        for (List<Long> ids : List.of(Collections.nCopies(51, 1L),
                LongStream.rangeClosed(1, 50).boxed().toList(), List.of(Long.MAX_VALUE))) {
            mvc.perform(post("/api/item/recycle").contentType("application/json")
                    .content(mapper.writeValueAsString(Map.of("itemIds", ids)))).andExpect(status().isOk());
            verify(items).recycle(ids.stream().distinct().sorted().toList());
        }
        clearInvocations(items);
        mvc.perform(post("/api/item/recycle").contentType("application/json").content(mapper.writeValueAsString(
                Map.of("itemIds", LongStream.rangeClosed(1, 51).boxed().toList())))).andExpect(status().isBadRequest());
        verifyNoInteractions(items);
    }

    @Test
    void businessAndAuditConflictsReturn409() throws Exception {
        when(items.recycle(List.of(9L))).thenThrow(new BusinessException(409, "物品已变化"))
                .thenThrow(new DataIntegrityViolationException("audit rejected"));
        for (int i = 0; i < 2; i++) {
            mvc.perform(post("/api/item/recycle").contentType("application/json")
                    .content("{\"itemIds\":[9]}")).andExpect(status().isConflict());
        }
    }
}
