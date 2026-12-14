package com.wangchen.tribulation;

import io.swagger.v3.oas.annotations.media.Schema;

/** One action in a persisted tribulation session. */
public record TribulationActionRequest(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, allowableValues = {"ENDURE", "TALISMAN", "HEAL", "ABORT"})
        String actionType,
        Long itemId,
        @Schema(description = "当前天劫的 active.id，用于阻止跨会话重放") String sessionId,
        @Schema(description = "当前天劫的 active.revision，服丹同样会改变此值", minimum = "0") Integer revision) { }
