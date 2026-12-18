package com.wangchen.battle.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.util.Map;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class GameWebSocketEndpointTest {
    private static ConfigurableApplicationContext context;
    private static int port;
    private static final ObjectMapper json = new ObjectMapper();

    @BeforeAll
    static void startServer() {
        context = new SpringApplicationBuilder(TestApplication.class).run(
                "--server.port=0", "--spring.config.name=ws-endpoint-test", "--spring.main.banner-mode=off",
                "--logging.level.root=ERROR", "--sa-token.is-print=false",
                "--wangchen.cors.allowed-origins=http://allowed.test");
        port = ((WebServerApplicationContext) context).getWebServer().getPort();
    }

    @AfterAll
    static void stopServer() { if (context != null) context.close(); }

    @Test
    void realUpgradePushesCurrentRespondsToPingAndBroadcastsActionsToBothTabs() throws Exception {
        var listener1 = new Listener();
        var listener2 = new Listener();
        try (HttpClient client = HttpClient.newHttpClient()) {
            WebSocket first = open(client, "good", "http://allowed.test", listener1);
            WebSocket second = open(client, "good", "http://allowed.test", listener2);
            try {
                assertThat(listener1.next().path("payload").path("revision").asInt()).isEqualTo(4);
                assertThat(listener2.next().path("payload").path("revision").asInt()).isEqualTo(4);
                first.sendText("{\"type\":\"PING\",\"reqId\":\"live-ping\"}", true).get(5, TimeUnit.SECONDS);
                JsonNode pong = listener1.next();
                assertThat(pong.path("type").asText()).isEqualTo("PONG");
                assertThat(pong.path("reqId").asText()).isEqualTo("live-ping");
                first.sendText("""
                        {"type":"BATTLE_ACTION","reqId":"live-turn","payload":{"expectedRevision":4,"actionType":"ATTACK"}}
                        """, true).get(5, TimeUnit.SECONDS);
                JsonNode update1 = listener1.next();
                JsonNode update2 = listener2.next();
                assertThat(update1.path("type").asText()).isEqualTo("BATTLE_UPDATE");
                assertThat(update1.path("reqId").asText()).isEqualTo("live-turn");
                assertThat(update1.path("payload").path("revision").asInt()).isEqualTo(5);
                assertThat(update1).isEqualTo(update2);
            } finally {
                first.abort();
                second.abort();
            }
        }
    }

    @Test
    void actualEndpointRejectsUntrustedOriginAndMissingOrInvalidTokens() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            assertThatThrownBy(() -> open(client, "good", "http://evil.test", new Listener()))
                    .hasCauseInstanceOf(WebSocketHandshakeException.class);
            assertThatThrownBy(() -> open(client, "bad", "http://allowed.test", new Listener()))
                    .hasCauseInstanceOf(WebSocketHandshakeException.class);
            assertThatThrownBy(() -> client.newWebSocketBuilder().header("Origin", "http://allowed.test")
                    .buildAsync(URI.create("ws://127.0.0.1:" + port + "/ws/game"), new Listener()).get(5, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(WebSocketHandshakeException.class);
        }
    }

    @Test
    void explicitOriginsRejectWildcardConfiguration() {
        assertThatThrownBy(() -> new GameWebSocketConfig(mock(GameWebSocketHandler.class),
                mock(WsHandshakeInterceptor.class), "*" )).isInstanceOf(IllegalArgumentException.class);
    }

    private WebSocket open(HttpClient client, String token, String origin, Listener listener) throws Exception {
        return client.newWebSocketBuilder().header("Origin", origin)
                .buildAsync(URI.create("ws://127.0.0.1:" + port + "/ws/game?token=" + token), listener)
                .get(5, TimeUnit.SECONDS);
    }

    private static class Listener implements WebSocket.Listener {
        private final LinkedBlockingQueue<String> messages = new LinkedBlockingQueue<>();
        private final StringBuilder partial = new StringBuilder();
        @Override
        public void onOpen(WebSocket socket) { socket.request(1); }
        @Override
        public CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
            partial.append(data);
            if (last) { messages.add(partial.toString()); partial.setLength(0); }
            socket.request(1);
            return null;
        }
        JsonNode next() throws Exception {
            String message = messages.poll(5, TimeUnit.SECONDS);
            assertThat(message).as("received a real WebSocket text frame").isNotNull();
            return json.readTree(message);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableAutoConfiguration(exclude = DataSourceAutoConfiguration.class)
    @Import({GameWebSocketConfig.class, GameWebSocketHandler.class, WsHandshakeInterceptor.class, OnlineSessionRegistry.class})
    static class TestApplication {
        @Bean
        WsAuthenticator authenticator() {
            WsAuthenticator auth = mock(WsAuthenticator.class);
            when(auth.authenticate("good")).thenReturn(new WsIdentity("good", 7, 42));
            when(auth.authenticate("bad")).thenThrow(new BusinessException(40100, "登录失效"));
            return auth;
        }

        @Bean
        com.wangchen.raid.SecretRaidManager raids() {
            return mock(com.wangchen.raid.SecretRaidManager.class);
        }

        @Bean
        BattleActionHandler battles() {
            BattleActionHandler battles = mock(BattleActionHandler.class);
            when(battles.current(42)).thenReturn(Map.of("revision", 4));
            when(battles.action(eq(42L), any())).thenReturn(Map.of("revision", 5));
            return battles;
        }
    }
}
