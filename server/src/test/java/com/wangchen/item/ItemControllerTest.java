package com.wangchen.item;

import com.wangchen.common.BusinessException;
import com.wangchen.common.GlobalExceptionHandler;
import com.wangchen.player.PlayerService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ItemControllerTest {
    private final ItemService items = mock(ItemService.class);
    private final PlayerService players = mock(PlayerService.class);
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.standaloneSetup(new ItemController(items, players))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void pluralListReturnsOnlyTheCurrentPlayersItems() throws Exception {
        when(players.me()).thenReturn(Map.of("id", 4L, "items", List.of(Map.of("id", 9, "status", "BAG"))));
        mvc.perform(get("/api/items")).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data[0].id").value(9)).andExpect(jsonPath("$.data[0].status").value("BAG"));
        verify(players).me();
    }

    @Test
    void bothUseAndEquipRoutesReturnAMessageAndAddressTheSameOwnedItem() throws Exception {
        when(items.use(9L)).thenReturn(Map.of("message", "服用成功"));
        when(items.equip(9L)).thenReturn(Map.of("message", "穿戴成功"));
        for (String action : List.of("use", "equip")) {
            mvc.perform(post("/api/items/9/" + action)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.message").isString());
            mvc.perform(post("/api/item/" + action).contentType("application/json").content("{\"itemId\":9}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.message").isString());
        }
        verify(items, times(2)).use(9L);
        verify(items, times(2)).equip(9L);
    }

    @Test
    void unequipRoutesUseEitherTheOwnedItemOrTheCurrentPlayersSlot() throws Exception {
        when(items.unequip(9L)).thenReturn(Map.of("message", "卸下成功"));
        when(items.unequipSlot("WEAPON")).thenReturn(Map.of("message", "卸下成功"));
        mvc.perform(post("/api/item/unequip").contentType("application/json").content("{\"itemId\":9}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.message").value("卸下成功"));
        mvc.perform(post("/api/items/unequip/WEAPON")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.message").value("卸下成功"));
        verify(items).unequip(9L);
        verify(items).unequipSlot("WEAPON");
    }

    @Test
    void missingOrInvalidItemIdsAreRejectedBeforeCallingTheService() throws Exception {
        for (String body : List.of("{}", "null", "{\"itemId\":0}", "{\"itemId\":-1}")) {
            mvc.perform(post("/api/item/use").contentType("application/json").content(body)).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(items);
    }

    @Test
    void serviceOwnershipErrorsKeepTheBusinessStatus() throws Exception {
        when(items.equip(9L)).thenThrow(new BusinessException(404, "物品不存在或不属于当前角色"));
        mvc.perform(post("/api/items/9/equip")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404));
    }

    @Test
    void fractionalIdsCannotBeCoercedIntoAnOwnedItemId() throws Exception {
        for (String value : List.of("1.5", "1.0", "true", "null", "[]", "{}", "9223372036854775808")) {
            mvc.perform(post("/api/item/use").contentType("application/json").content("""
                            {"itemId":%s}
                            """.formatted(value)))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(items);
    }
}
