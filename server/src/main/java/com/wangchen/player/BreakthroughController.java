package com.wangchen.player;

import com.wangchen.common.ApiResponse;
import com.wangchen.common.BusinessException;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping({"/api/player", "/api/v1/player"})
public class BreakthroughController {
    private final BreakthroughService service;
    public BreakthroughController(BreakthroughService service) { this.service = service; }

    @GetMapping("/breakthrough-preview")
    public ApiResponse<Map<String, Object>> preview() { return ApiResponse.ok(service.preview()); }

    @PostMapping("/breakthrough")
    public ApiResponse<Map<String, Object>> breakthrough(@RequestBody Request request) {
        if (request == null) throw new BusinessException(400, "请提交突破参数");
        JsonNode pills = request.pillCount();
        if (pills != null && !pills.isNull() && (!pills.isIntegralNumber() || !pills.canConvertToInt()))
            throw new BusinessException(400, "破境丹数量须为整数");
        int count = pills == null || pills.isNull() ? 0 : pills.intValue();
        return ApiResponse.ok(request.pillCode() == null ? service.breakthrough(count) : service.breakthrough(count, request.pillCode()));
    }
    public record Request(JsonNode pillCount, String pillCode) { }
}
