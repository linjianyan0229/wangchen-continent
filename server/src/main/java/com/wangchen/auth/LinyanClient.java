package com.wangchen.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.wangchen.common.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Map;

@Component
class LinyanClient {
    private static final Logger log = LoggerFactory.getLogger(LinyanClient.class);
    private final RestClient http;
    private final String gameId;
    private final String slug;
    private final String secret;
    private volatile boolean verified;

    LinyanClient(RestClient linyanHttp, @Value("${linyan.game-id}") String gameId,
                 @Value("${linyan.slug}") String slug, @Value("${linyan.platform-secret}") String secret) {
        this.http = linyanHttp;
        this.gameId = gameId;
        this.slug = slug;
        this.secret = secret;
    }

    @EventListener(ApplicationReadyEvent.class)
    void verify() {
        if (gameId.isBlank() && secret.isBlank()) return;
        verified = false;
        if (!gameId.isBlank() && gameId.length() <= 128 && !secret.isBlank() && !slug.isBlank()) {
            try {
                JsonNode result = post("provider/verify", Map.of("version", "1.0"));
                verified = result.path("ok").isBoolean() && result.path("ok").booleanValue()
                        && gameId.equals(result.path("platformGameId").textValue())
                        && slug.equals(result.path("slug").textValue());
            } catch (BusinessException ignored) {
                // Do not log upstream bodies, headers or transport exceptions.
            }
        }
        if (verified) log.info("游戏平台凭据验证通过");
        else log.warn("游戏平台凭据验证未通过，平台登录已停用。检查配置和网络后重启服务。");
    }

    String gameId() {
        if (!verified) throw new BusinessException(503, "游戏平台登录暂未开放，请稍后再试。");
        return gameId;
    }

    String slug() { return slug; }

    String exchange(String ticket) {
        JsonNode result = post("tickets/exchange", Map.of("ticket", ticket));
        if ((result.has("ok") && !result.path("ok").booleanValue())
                || (result.has("platformGameId") && !gameId.equals(result.path("platformGameId").textValue()))
                || (result.has("gameId") && !gameId.equals(result.path("gameId").textValue()))) {
            throw invalidTicket();
        }
        return result.path("openId").textValue();
    }

    void acknowledge(String openId, long userId) {
        try {
            if (post("players/ack", Map.of("openId", openId, "providerPlayerId", Long.toString(userId)))
                    .path("ok").booleanValue()) return;
        } catch (BusinessException ignored) {
            // This optional callback must never invalidate an already committed login.
        }
        log.warn("游戏平台 UID 回执失败");
    }

    private JsonNode post(String endpoint, Map<String, String> body) {
        try {
            JsonNode result = http.post().uri(endpoint)
                    .header("X-Linyan-Game-Id", gameId)
                    .header("X-Linyan-Platform-Secret", secret)
                    .contentType(MediaType.APPLICATION_JSON).body(body)
                    .retrieve().onStatus(status -> status.value() != 200, (request, response) -> {
                        int status = response.getStatusCode().value();
                        if (status == 400) throw invalidTicket();
                        if (status == 409) throw new BusinessException(409, "平台游戏暂时不可用，请稍后重新启动。");
                        throw unavailable();
                    }).body(JsonNode.class);
            if (result == null || !result.isObject()) throw unavailable();
            return result;
        } catch (RestClientException | IllegalArgumentException failure) {
            throw unavailable();
        }
    }

    static BusinessException invalidTicket() {
        return new BusinessException(400, "入口凭证无效、已过期或已使用，请从游戏中心重新启动。");
    }

    private static BusinessException unavailable() {
        return new BusinessException(502, "无法连接游戏平台，请稍后从游戏中心重新启动。");
    }
}
