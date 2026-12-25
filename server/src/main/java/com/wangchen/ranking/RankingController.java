package com.wangchen.ranking;

import com.wangchen.common.ApiResponse;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/ranking")
public class RankingController {
    private final RankingService service;

    public RankingController(RankingService service) { this.service = service; }

    @GetMapping("/fallen")
    public ApiResponse<RankingService.FallenRanking> fallen(
            @Schema(allowableValues = {"LATEST", "REALM"}) @RequestParam(defaultValue = "LATEST") String sort,
            @Schema(minimum = "1") @RequestParam(defaultValue = "1") int page,
            @Schema(minimum = "1", maximum = "50") @RequestParam(defaultValue = "20") int pageSize) {
        return ApiResponse.ok(service.fallen(sort, page, pageSize));
    }

    @PostMapping("/fallen/{fallenId}/tribute")
    public ApiResponse<RankingService.TributeResult> tribute(@PathVariable long fallenId) {
        return ApiResponse.ok(service.tribute(fallenId));
    }

    @GetMapping
    public ApiResponse<RankingResponse> ranking(@Schema(allowableValues = {"REALM", "POWER", "TOWER", "CONTRIBUTION"}) @RequestParam(defaultValue = "REALM") String type,
                                                @RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.ok(service.ranking(type, limit));
    }
}
