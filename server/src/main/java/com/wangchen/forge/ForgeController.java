package com.wangchen.forge;

import com.fasterxml.jackson.databind.JsonNode;
import com.wangchen.common.ApiResponse;
import com.wangchen.common.BusinessException;
import com.wangchen.forge.ForgeService.ForgeInfo;
import com.wangchen.forge.ForgeService.ForgeResult;

import io.swagger.v3.oas.annotations.media.Schema;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/forge")
public class ForgeController {
    private final ForgeService forge;

    public ForgeController(ForgeService forge) {
        this.forge = forge;
    }

    public record ForgeRequest(@Schema(implementation = Long.class) JsonNode itemId) {}

    public record ReforgeRequest(
            @Schema(implementation = Long.class) JsonNode itemId,
            @Schema(implementation = Integer.class) JsonNode lockIndex) {}

    public record ForgeConfirm(
            @Schema(implementation = Long.class) JsonNode itemId,
            @Schema(implementation = Boolean.class) JsonNode accept) {}

    @GetMapping("/info")
    public ApiResponse<ForgeInfo> info() {
        return ApiResponse.ok(forge.info());
    }

    @PostMapping("/enhance")
    public ApiResponse<ForgeResult> enhance(@RequestBody ForgeRequest request) {
        return ApiResponse.ok(forge.enhance(id(request.itemId())));
    }

    @PostMapping("/reforge")
    public ApiResponse<ForgeResult> reforge(@RequestBody ReforgeRequest request) {
        var index = request.lockIndex();
        if (index != null
                && !index.isNull()
                && (!index.isIntegralNumber() || !index.canConvertToInt()))
            throw new BusinessException(400, "请选择有效词条");
        return ApiResponse.ok(
                forge.reforge(
                        id(request.itemId()),
                        index == null || index.isNull() ? null : index.intValue()));
    }

    @PostMapping("/reforge/confirm")
    public ApiResponse<ForgeResult> confirm(@RequestBody ForgeConfirm request) {
        if (request.accept() == null || !request.accept().isBoolean())
            throw new BusinessException(400, "请明确选择保留或替换");
        return ApiResponse.ok(forge.confirm(id(request.itemId()), request.accept().booleanValue()));
    }

    private static long id(JsonNode node) {
        if (node == null
                || !node.isIntegralNumber()
                || !node.canConvertToLong()
                || node.longValue() <= 0) throw new BusinessException(400, "请提供有效的 itemId");
        return node.longValue();
    }
}
