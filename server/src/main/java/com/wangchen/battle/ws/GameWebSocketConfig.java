package com.wangchen.battle.ws;

import java.util.Arrays;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;

@Configuration
@EnableWebSocket
public class GameWebSocketConfig implements WebSocketConfigurer {
    private final GameWebSocketHandler handler;
    private final WsHandshakeInterceptor handshake;
    private final String[] origins;

    public GameWebSocketConfig(GameWebSocketHandler handler, WsHandshakeInterceptor handshake,
                               @Value("${wangchen.cors.allowed-origins}") String origins) {
        this.handler = handler;
        this.handshake = handshake;
        this.origins = Arrays.stream(origins.split(",")).map(String::trim)
                .filter(origin -> !origin.isEmpty()).toArray(String[]::new);
        if (Arrays.stream(this.origins).anyMatch(origin -> origin.contains("*"))) {
            throw new IllegalArgumentException("WebSocket allowed origins must be explicit origins");
        }
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(handler, "/ws/game").addInterceptors(handshake).setAllowedOrigins(origins);
    }

    @Bean
    public ServletServerContainerFactoryBean gameWebSocketContainer() {
        ServletServerContainerFactoryBean container = new ServletServerContainerFactoryBean();
        container.setMaxTextMessageBufferSize(GameWebSocketHandler.MAX_TEXT_BYTES);
        container.setMaxBinaryMessageBufferSize(GameWebSocketHandler.MAX_TEXT_BYTES);
        container.setMaxSessionIdleTimeout(75_000L);
        container.setAsyncSendTimeout(10_000L);
        return container;
    }
}
