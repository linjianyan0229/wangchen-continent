package com.wangchen.ranking;

import com.wangchen.common.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/ranking")
public class RankingController {
    private final RankingService service;

    public RankingController(RankingService service) { this.service = service; }

    @GetMapping
    public ApiResponse<RankingResponse> ranking(@RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.ok(service.ranking(limit));
    }
}
