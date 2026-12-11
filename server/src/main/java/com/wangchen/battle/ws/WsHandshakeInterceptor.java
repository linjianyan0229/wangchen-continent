package com.wangchen.battle.ws;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

@Component
public class WsHandshakeInterceptor implements HandshakeInterceptor {
    private final WsAuthenticator authenticator;
    private final ObjectMapper json;

    public WsHandshakeInterceptor(WsAuthenticator authenticator, ObjectMapper json) {
        this.authenticator = authenticator;
        this.json = json;
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler handler, Map<String, Object> attributes) throws Exception {
        attributes.remove(WsIdentity.ATTRIBUTE);
        try {
            List<String> tokens = UriComponentsBuilder.fromUri(request.getURI()).build()
                    .getQueryParams().get("token");
            if (tokens == null || tokens.size() != 1 || tokens.getFirst() == null) {
                throw new BusinessException(40100, "请提供唯一的登录 token");
            }
            String token = UriUtils.decode(tokens.getFirst(), StandardCharsets.UTF_8);
            attributes.put(WsIdentity.ATTRIBUTE, authenticator.authenticate(token));
            return true;
        } catch (BusinessException exception) {
            int status = switch (exception.getCode()) {
                case 403, 40300 -> 403;
                case 404, 40400 -> 404;
                default -> 401;
            };
            return reject(response, status, exception.getCode(), exception.getMessage());
        } catch (IllegalArgumentException exception) {
            return reject(response, 401, 40100, "登录 token 格式不正确");
        } catch (Exception exception) {
            return reject(response, 500, 50000, "服务暂时不可用，请稍后重试");
        }
    }

    private boolean reject(ServerHttpResponse response, int status, int code, String message) throws Exception {
        response.setStatusCode(HttpStatus.valueOf(status));
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        response.getHeaders().setCacheControl("no-store");
        json.writeValue(response.getBody(), WsEnvelope.error(null, code, message));
        return false;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler handler, Exception exception) {}
}
