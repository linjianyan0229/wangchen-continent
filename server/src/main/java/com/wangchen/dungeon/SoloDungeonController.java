package com.wangchen.dungeon;

import com.wangchen.common.ApiResponse;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/solo-dungeons")
public class SoloDungeonController {
    private final SoloDungeonService service;

    public SoloDungeonController(SoloDungeonService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<SoloDungeonService.SoloDungeonStatus>> list() {
        return ApiResponse.ok(service.list());
    }

    @PostMapping("/{code}/challenge")
    public ApiResponse<SoloDungeonService.SoloDungeonResult> challenge(@PathVariable String code) {
        return ApiResponse.ok(service.challenge(code));
    }

    @PostMapping("/{code}/sweep")
    public ApiResponse<SoloDungeonService.SoloDungeonResult> sweep(@PathVariable String code) {
        return ApiResponse.ok(service.sweep(code));
    }

    @PostMapping("/{code}/unlock-extra")
    public ApiResponse<SoloDungeonService.SoloDungeonProgress> unlockExtra(@PathVariable String code) {
        return ApiResponse.ok(service.unlockExtra(code));
    }

    @GetMapping("/logs")
    public ApiResponse<List<SoloDungeonService.SoloDungeonLog>> logs() {
        return ApiResponse.ok(service.logs());
    }
}
