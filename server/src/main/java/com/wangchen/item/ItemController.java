package com.wangchen.item;

import com.wangchen.common.ApiResponse;
import com.wangchen.common.BusinessException;
import com.wangchen.player.PlayerService;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class ItemController {
    private final ItemService items;
    private final PlayerService players;

    public ItemController(ItemService items, PlayerService players) {
        this.items = items;
        this.players = players;
    }

    @GetMapping({"/items", "/item"})
    public ApiResponse<Object> list() {
        return ApiResponse.ok(players.me().get("items"));
    }

    @PostMapping("/items/{id}/use")
    public ApiResponse<Map<String, Object>> useById(@PathVariable("id") Long id) {
        return ApiResponse.ok(items.use(id));
    }

    @PostMapping("/items/{id}/equip")
    public ApiResponse<Map<String, Object>> equipById(@PathVariable("id") Long id) {
        return ApiResponse.ok(items.equip(id));
    }

    @PostMapping("/items/unequip/{slot}")
    public ApiResponse<Map<String, Object>> unequipBySlot(@PathVariable("slot") String slot) {
        return ApiResponse.ok(items.unequipSlot(slot));
    }

    @PostMapping("/item/use")
    public ApiResponse<Map<String, Object>> use(@RequestBody ItemRequest request) {
        return ApiResponse.ok(items.use(id(request)));
    }

    @PostMapping("/item/equip")
    public ApiResponse<Map<String, Object>> equip(@RequestBody ItemRequest request) {
        return ApiResponse.ok(items.equip(id(request)));
    }

    @PostMapping("/item/unequip")
    public ApiResponse<Map<String, Object>> unequip(@RequestBody ItemRequest request) {
        return ApiResponse.ok(items.unequip(id(request)));
    }

    @PostMapping("/v1/item/recycle")
    public ApiResponse<Map<String, Object>> recycleEquipment(@RequestBody ItemRecycleRequest request) {
        var ids = request.ids();
        if (ids.size() != request.itemIds().size()) throw new BusinessException(400, "请勿重复选择同一件装备");
        return ApiResponse.ok(items.recycle(ids));
    }

    // The unversioned route accepts repeated IDs but only credits each item once.
    @PostMapping("/item/recycle")
    public ApiResponse<Map<String, Object>> recycle(@RequestBody ItemRecycleRequest request) {
        return ApiResponse.ok(items.recycle(request.ids()));
    }

    private static Long id(ItemRequest request) {
        if (request == null || request.itemId() == null || !request.itemId().isIntegralNumber()
                || !request.itemId().canConvertToLong() || request.itemId().longValue() <= 0) {
            throw new BusinessException(400, "请提供有效的 itemId");
        }
        return request.itemId().longValue();
    }

    public record ItemRequest(JsonNode itemId) { }
}
