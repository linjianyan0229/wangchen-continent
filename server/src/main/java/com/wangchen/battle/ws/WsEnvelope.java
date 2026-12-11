package com.wangchen.battle.ws;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.ALWAYS)
public record WsEnvelope(String type, String reqId, long ts, Object payload) {
    public static WsEnvelope of(String type, String reqId, Object payload) {
        return new WsEnvelope(type, reqId, System.currentTimeMillis(), payload);
    }

    public static WsEnvelope error(String reqId, int code, String message) {
        return of("ERROR", reqId, new ErrorPayload(code, message, reqId));
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record ErrorPayload(int code, String message, String reqId) {}
}
