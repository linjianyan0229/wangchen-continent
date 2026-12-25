package com.wangchen.tower;

import com.wangchen.common.ApiResponse;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/tower")
public class TowerController {
    private final TowerService service;
    public TowerController(TowerService service) { this.service = service; }
    @GetMapping("/status") public ApiResponse<TowerService.TowerStatus> status() { return ApiResponse.ok(service.status()); }
    @PostMapping("/challenge") public ApiResponse<TowerService.TowerResult> challenge() { return ApiResponse.ok(service.challenge()); }
    @GetMapping("/logs") public ApiResponse<List<TowerService.TowerLog>> logs() { return ApiResponse.ok(service.logs()); }
}
