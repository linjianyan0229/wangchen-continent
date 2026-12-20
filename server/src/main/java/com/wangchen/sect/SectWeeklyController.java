package com.wangchen.sect;

import com.wangchen.common.ApiResponse;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/sects/me")
public class SectWeeklyController {
    private final SectWeeklyService weekly;

    public SectWeeklyController(SectWeeklyService weekly) {
        this.weekly = weekly;
    }

    public record SectPurchase(String goodsCode) {}

    @GetMapping("/shop")
    public ApiResponse<SectWeeklyService.SectShop> shop() {
        return ApiResponse.ok(weekly.shop());
    }

    @PostMapping("/shop/buy")
    public ApiResponse<SectWeeklyService.SectShop> purchase(@RequestBody SectPurchase request) {
        return ApiResponse.ok(weekly.buy(request.goodsCode()));
    }

    @GetMapping("/weekly-boss")
    public ApiResponse<SectWeeklyService.WeeklyBoss> weeklyBoss() {
        return ApiResponse.ok(weekly.boss());
    }

    @PostMapping("/weekly-boss/attack")
    public ApiResponse<SectWeeklyService.WeeklyBoss> strike() {
        return ApiResponse.ok(weekly.attack());
    }
}
