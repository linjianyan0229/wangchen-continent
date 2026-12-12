package com.wangchen.sect;

import com.fasterxml.jackson.databind.JsonNode;
import com.wangchen.common.ApiResponse;
import com.wangchen.common.BusinessException;
import com.wangchen.sect.SectQueries.SectMe;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/sects")
public class SectController {
    private final SectService sects;
    private final SectQueries queries;

    public SectController(SectService sects, SectQueries queries) {
        this.sects = sects;
        this.queries = queries;
    }

    public record SectSettings(String name, String joinMode, String notice) {}
    public record SectApply(String message) {}
    public record SectReview(@io.swagger.v3.oas.annotations.media.Schema(implementation = Boolean.class) JsonNode approve) {}
    public record SectCheckin(String type) {}
    public record SectRole(String role) {}

    @GetMapping
    public ApiResponse<SectQueries.SectPage> list(@RequestParam(defaultValue = "1") int page) {
        return ApiResponse.ok(queries.list(page));
    }

    @GetMapping("/me")
    public ApiResponse<SectMe> me() {
        return ApiResponse.ok(queries.me());
    }

    @PostMapping
    public ApiResponse<SectMe> create(@RequestBody SectSettings request) {
        return ApiResponse.ok(sects.create(request.name(), request.joinMode(), request.notice()));
    }

    @PostMapping("/{id}/apply")
    public ApiResponse<SectMe> apply(@PathVariable long id, @RequestBody(required = false) SectApply request) {
        return ApiResponse.ok(sects.apply(id, request == null ? null : request.message()));
    }

    @PostMapping("/me/applications/{appId}/review")
    public ApiResponse<SectMe> review(@PathVariable long appId, @RequestBody SectReview request) {
        if (request.approve() == null || !request.approve().isBoolean())
            throw new BusinessException(400, "请明确选择通过或拒绝");
        return ApiResponse.ok(sects.review(appId, request.approve().booleanValue()));
    }

    @PostMapping("/me/checkin")
    public ApiResponse<SectMe> checkin(@RequestBody SectCheckin request) {
        return ApiResponse.ok(sects.checkin(request.type()));
    }

    @PostMapping("/me/upgrade-vein")
    public ApiResponse<SectMe> upgradeVein() {
        return ApiResponse.ok(sects.upgradeVein());
    }

    @PostMapping("/me/members/{playerId}/role")
    public ApiResponse<SectMe> role(@PathVariable long playerId, @RequestBody SectRole request) {
        return ApiResponse.ok(sects.role(playerId, request.role()));
    }

    @DeleteMapping("/me/members/{playerId}")
    public ApiResponse<SectMe> kick(@PathVariable long playerId) {
        return ApiResponse.ok(sects.kick(playerId));
    }

    @PostMapping("/me/leave")
    public ApiResponse<SectMe> leave() {
        return ApiResponse.ok(sects.leave());
    }

    @PutMapping("/me/settings")
    public ApiResponse<SectMe> settings(@RequestBody SectSettings request) {
        return ApiResponse.ok(sects.settings(request.name(), request.joinMode(), request.notice()));
    }

    @DeleteMapping("/me")
    public ApiResponse<SectMe> disband() {
        return ApiResponse.ok(sects.disband());
    }
}
