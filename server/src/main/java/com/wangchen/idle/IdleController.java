package com.wangchen.idle;

import com.wangchen.common.ApiResponse;
import com.wangchen.common.BusinessException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/idle")
public class IdleController {
    private final IdleService idleService;

    public IdleController(IdleService idleService) {
        this.idleService = idleService;
    }

    @PostMapping("/settle")
    public ApiResponse<IdleResult> settle() {
        return ApiResponse.ok(idleService.settle());
    }

    @PostMapping("/switch-region")
    public ApiResponse<IdleResult> switchRegion(@RequestBody SwitchRegionRequest request) {
        if (request == null) {
            throw new BusinessException(400, "请选择挂机地区");
        }
        return ApiResponse.ok(idleService.switchRegion(request.regionCode()));
    }

    public record SwitchRegionRequest(String regionCode) { }
}
