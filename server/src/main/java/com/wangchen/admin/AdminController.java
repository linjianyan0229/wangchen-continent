package com.wangchen.admin;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.wangchen.chat.ChatMessage;
import com.wangchen.common.ApiResponse;
import com.wangchen.common.WithAiNotice;
import com.wangchen.gamedata.GameDataController.ItemDefinition;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
public class AdminController {
    private final AdminService service;

    public AdminController(AdminService service) {
        this.service = service;
    }

    @GetMapping("/users")
    public ApiResponse<AdminService.UserPage> users(@RequestParam(defaultValue = "") String q,
                                                  @RequestParam(defaultValue = "1") int page,
                                                  @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(service.users(q, page, size));
    }

    public record Advertisement(@Schema(maxLength = 200) String content) {}

    @PostMapping("/ads")
    public ApiResponse<ChatMessage> publishAd(@RequestBody Advertisement request) {
        return ApiResponse.ok(service.publishAd(StpUtil.getLoginIdAsLong(), request.content()));
    }

    public record ItemCatalogResponse(int code, String message, List<ItemDefinition> data) implements WithAiNotice {}

    @GetMapping("/items")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ItemCatalogResponse.class)))
    public ApiResponse<JsonNode> items() {
        return ApiResponse.ok(service.items());
    }
}
