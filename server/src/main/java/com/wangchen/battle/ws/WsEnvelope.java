package com.wangchen.battle.ws;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.wangchen.common.WithAiNotice;

@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"type", "reqId", "ts", "aiNotice", "payload"})
public record WsEnvelope(String type, String reqId, long ts, Object payload) implements WithAiNotice {
    public static WsEnvelope of(String type, String reqId, Object payload) {
        return new WsEnvelope(type, reqId, System.currentTimeMillis(), payload);
    }

    public static WsEnvelope error(String reqId, int code, String message) {
        return of("ERROR", reqId, new ErrorPayload(code, message, reqId));
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record ErrorPayload(int code, String message, String reqId) {}
}
