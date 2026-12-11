package com.wangchen.battle.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class GameWebSocketHandlerTest {
    private final ObjectMapper json = new ObjectMapper();
    private BattleActionHandler battles;
    private WsAuthenticator auth;
    private OnlineSessionRegistry registry;
    private GameWebSocketHandler handler;

    @BeforeEach
    void setup() {
        battles = mock(BattleActionHandler.class);
        auth = mock(WsAuthenticator.class);
        registry = new OnlineSessionRegistry(json);
        handler = new GameWebSocketHandler(battles, auth, registry, json);
    }

    @Test
    void initialConnectionPushesCurrentSnapshotOnlyToTheNewConnection() throws Exception {
        when(battles.current(42)).thenReturn(Map.of("revision", 9));
        Peer first = connect("a", 42);
        Peer second = connect("b", 42);
        assertThat(first.messages).hasSize(1);
        assertThat(second.messages).hasSize(1);
        assertThat(first.last().path("type").asText()).isEqualTo("BATTLE_UPDATE");
        assertThat(first.last().path("payload").path("revision").asInt()).isEqualTo(9);
        assertThat(first.last().path("reqId").isNull()).isTrue();
        assertThat(first.last().path("ts").asLong()).isPositive();
        assertThat(registry.connections(42)).hasSize(2);
    }

    @Test
    void emptyCurrentSendsNothingAndPingReturnsPongWithOriginalReqId() throws Exception {
        Peer first = connect("a", 42);
        Peer second = connect("b", 42);
        assertThat(first.messages).isEmpty();
        text(first, """
                {"type":"PING","reqId":"心跳-1","ts":1}
                """);
        assertThat(first.last().path("type").asText()).isEqualTo("PONG");
        assertThat(first.last().path("reqId").asText()).isEqualTo("心跳-1");
        assertThat(first.last().path("ts").asLong()).isGreaterThan(1);
        assertThat(second.messages).isEmpty();
        verify(battles, never()).action(anyLong(), any());
    }

    @Test
    void actionUsesBoundPlayerPassesPayloadUnchangedAndBroadcastsOnlyToThatPlayersConnections() throws Exception {
        Peer first = connect("a", 42);
        Peer second = connect("b", 42);
        Peer outsider = connect("c", 77);
        String body = """
                {"type":"BATTLE_ACTION","reqId":"turn-1","payload":{
                  "battleId":"battle-42","actionType":"ATTACK","expectedRevision":7,"playerId":77}}
                """;
        JsonNode payload = json.readTree(body).get("payload");
        when(battles.action(42, payload)).thenReturn(Map.of("revision", 8));
        text(first, body);
        verify(battles).action(42, payload);
        assertThat(first.messages).hasSize(1);
        assertThat(second.messages).hasSize(1);
        assertThat(outsider.messages).isEmpty();
        assertThat(first.last()).isEqualTo(second.last());
        assertThat(first.last().path("reqId").asText()).isEqualTo("turn-1");
        assertThat(first.last().path("payload").path("revision").asInt()).isEqualTo(8);
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "1.0", "1.2", "\"1\"", "true", "-1", "9223372036854775808", "{}", "[]"})
    void expectedRevisionRejectsNonIntegralNegativeOrOverflowValues(String revision) throws Exception {
        Peer peer = connect("a", 42);
        text(peer, "{\"type\":\"BATTLE_ACTION\",\"reqId\":\"bad-revision\",\"payload\":{\"expectedRevision\":"
                + revision + "}}");
        assertError(peer, 40000, "bad-revision");
        verify(battles, never()).action(anyLong(), any());
    }

    @Test
    void missingRevisionAndNonObjectPayloadAreRejected() throws Exception {
        Peer peer = connect("a", 42);
        for (String payload : List.of("{}", "null", "[]", "\"x\"")) {
            text(peer, "{\"type\":\"BATTLE_ACTION\",\"reqId\":\"missing\",\"payload\":" + payload + "}");
            assertError(peer, 40000, "missing");
        }
        verify(battles, never()).action(anyLong(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "9223372036854775807"})
    void acceptsNonnegativeLongRevisionBoundaries(String revision) throws Exception {
        Peer peer = connect("a", 42);
        when(battles.action(eq(42L), any())).thenReturn(Map.of("ok", true));
        text(peer, "{\"type\":\"BATTLE_ACTION\",\"payload\":{\"expectedRevision\":" + revision + "}}");
        assertThat(peer.last().path("type").asText()).isEqualTo("BATTLE_UPDATE");
        verify(battles).action(eq(42L), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{", "null", "[]", "1", "{} {}", "{\"type\":\"PING\",\"type\":\"BATTLE_ACTION\"}", "{\"type\":4}"})
    void rejectsMalformedNonObjectDuplicateOrTrailingJson(String message) throws Exception {
        Peer peer = connect("a", 42);
        text(peer, message);
        assertError(peer, 40000, null);
        verify(battles, never()).action(anyLong(), any());
        verify(auth).received(peer.identity);
    }

    @Test
    void unsupportedChatAndServerTypesAreRejectedWithReqId() throws Exception {
        Peer peer = connect("a", 42);
        for (String type : List.of("CHAT_SEND", "PONG", "BATTLE_UPDATE", "")) {
            text(peer, "{\"type\":\"" + type + "\",\"reqId\":\"unsupported\"}");
            assertError(peer, 40000, "unsupported");
        }
        verify(battles, never()).action(anyLong(), any());
    }

    @Test
    void reqIdMustBeStringAndIsNeverCoercedOrTruncated() throws Exception {
        Peer peer = connect("a", 42);
        text(peer, "{\"type\":\"PING\",\"reqId\":99}");
        assertError(peer, 40000, null);
        text(peer, "{\"type\":\"PING\",\"reqId\":\"" + "x".repeat(129) + "\"}");
        assertError(peer, 40000, null);
    }

    @Test
    void preservesBusinessGetCodeAndKeepsSocketAvailableForRetry() throws Exception {
        Peer first = connect("a", 42);
        Peer second = connect("b", 42);
        when(battles.action(eq(42L), any())).thenThrow(new BusinessException(40902, "战斗版本已过期"));
        text(first, action("retry"));
        assertError(first, 40902, "retry");
        assertThat(first.last().path("payload").path("message").asText()).isEqualTo("战斗版本已过期");
        assertThat(second.messages).isEmpty();
        verify(first.socket, never()).close(any());
    }

    @Test
    void internalFailureDoesNotLeakExceptionDetails() throws Exception {
        Peer peer = connect("a", 42);
        when(battles.action(eq(42L), any())).thenThrow(new IllegalStateException("secret-token SQL password"));
        text(peer, action("error"));
        assertError(peer, 50000, "error");
        assertThat(peer.last().toString()).doesNotContain("secret-token", "SQL", "password");
    }

    @Test
    void revokedTokenOnPingIsRejectedBeforeCallingCoreAndRemovedFromRegistry() throws Exception {
        Peer first = connect("a", 42);
        Peer second = connect("b", 42);
        doThrow(new BusinessException(40100, "登录已失效")).when(auth).received(first.identity);
        text(first, "{\"type\":\"PING\",\"reqId\":\"revoked\"}");
        assertError(first, 40100, "revoked");
        verify(first.socket).close(CloseStatus.POLICY_VIOLATION);
        assertThat(registry.connections(42)).hasSize(1);
        assertThat(second.messages).isEmpty();
        verify(battles, never()).action(anyLong(), any());
    }

    @Test
    void disabledAccountCannotSendAction() throws Exception {
        Peer peer = connect("a", 42);
        doThrow(new BusinessException(40300, "账号已停用")).when(auth).received(peer.identity);
        text(peer, action("disabled"));
        assertError(peer, 40300, "disabled");
        assertThat(registry.connections(42)).isEmpty();
        verify(battles, never()).action(anyLong(), any());
    }

    @Test
    void revokedRecipientNeverReceivesBattleUpdateButOtherTabsStillReceiveIt() throws Exception {
        Peer sender = connect("a", 42);
        Peer revoked = connect("b", 42);
        Peer healthy = connect("c", 42);
        doThrow(new BusinessException(40100, "登录已失效")).when(auth).revalidate(revoked.identity);
        when(battles.action(eq(42L), any())).thenReturn(Map.of("revision", 1));
        text(sender, action("turn"));
        assertError(revoked, 40100, "turn");
        assertThat(sender.last().path("type").asText()).isEqualTo("BATTLE_UPDATE");
        assertThat(healthy.last().path("type").asText()).isEqualTo("BATTLE_UPDATE");
        assertThat(registry.connections(42)).hasSize(2);
    }

    @Test
    void brokenSendDoesNotPreventDeliveryToOtherConnections() throws Exception {
        Peer sender = connect("a", 42);
        Peer broken = connect("b", 42);
        Peer healthy = connect("c", 42);
        doThrow(new IOException("disconnected")).when(broken.socket).sendMessage(any());
        when(battles.action(eq(42L), any())).thenReturn(Map.of("revision", 1));
        text(sender, action("turn"));
        assertThat(sender.last().path("type").asText()).isEqualTo("BATTLE_UPDATE");
        assertThat(healthy.last().path("type").asText()).isEqualTo("BATTLE_UPDATE");
        assertThat(registry.connections(42)).hasSize(2);
    }

    @Test
    void brokenRecipientErrorResponseAndCloseDoNotAbortOtherBroadcasts() throws Exception {
        Peer sender = connect("a", 42);
        Peer broken = connect("b", 42);
        Peer healthy = connect("c", 42);
        doThrow(new BusinessException(40100, "失效")).when(auth).revalidate(broken.identity);
        doThrow(new IllegalStateException("send failed")).when(broken.socket).sendMessage(any());
        doThrow(new IOException("close failed")).when(broken.socket).close(any());
        when(battles.action(eq(42L), any())).thenReturn(Map.of("revision", 1));
        text(sender, action("turn"));
        assertThat(sender.last().path("type").asText()).isEqualTo("BATTLE_UPDATE");
        assertThat(healthy.last().path("type").asText()).isEqualTo("BATTLE_UPDATE");
        assertThat(registry.connections(42)).hasSize(2);
    }

    @Test
    void closeAndTransportErrorRemoveOnlyTheirOwnConnection() throws Exception {
        Peer first = connect("a", 42);
        Peer second = connect("b", 42);
        handler.afterConnectionClosed(first.socket, CloseStatus.NORMAL);
        handler.afterConnectionClosed(first.socket, CloseStatus.NORMAL);
        assertThat(registry.connections(42)).hasSize(1);
        handler.handleTransportError(second.socket, new IOException("reset"));
        assertThat(registry.connections(42)).isEmpty();
        verify(second.socket).close(CloseStatus.SERVER_ERROR);
    }

    @Test
    void binaryAndOversizedMessagesCloseAndNeverCallCore() throws Exception {
        Peer binary = connect("a", 42);
        handler.handleMessage(binary.socket, new BinaryMessage(new byte[] {1, 2}));
        assertError(binary, 40000, null);
        verify(binary.socket).close(CloseStatus.NOT_ACCEPTABLE);
        Peer huge = connect("b", 42);
        text(huge, "x".repeat(GameWebSocketHandler.MAX_TEXT_BYTES + 1));
        assertError(huge, 41300, null);
        verify(huge.socket).close(CloseStatus.TOO_BIG_TO_PROCESS);
        verify(battles, never()).action(anyLong(), any());
    }

    @Test
    void invalidIdentityBeforeInitialSnapshotClosesWithoutCoreAccess() throws Exception {
        Peer peer = peer("a", 42);
        doThrow(new BusinessException(40100, "失效")).when(auth).received(peer.identity);
        handler.afterConnectionEstablished(peer.socket);
        assertThat(registry.connections(42)).isEmpty();
        verify(peer.socket).close(CloseStatus.POLICY_VIOLATION);
        verifyNoInteractions(battles);
    }

    @Test
    void actionsAndBroadcastsAreOrderedAcrossConnections() throws Exception {
        Peer first = connect("a", 42);
        Peer second = connect("b", 42);
        AtomicInteger concurrent = new AtomicInteger();
        AtomicInteger maxConcurrent = new AtomicInteger();
        AtomicInteger revision = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        when(battles.action(eq(42L), any())).thenAnswer(invocation -> {
            int active = concurrent.incrementAndGet();
            maxConcurrent.accumulateAndGet(active, Math::max);
            try { return Map.of("revision", revision.incrementAndGet()); }
            finally { concurrent.decrementAndGet(); }
        });
        try (var executor = Executors.newFixedThreadPool(6)) {
            var futures = new ArrayList<java.util.concurrent.Future<?>>();
            for (int i = 0; i < 20; i++) {
                Peer peer = i % 2 == 0 ? first : second;
                futures.add(executor.submit(() -> {
                    try {
                        start.await();
                        text(peer, action("parallel"));
                    } catch (Exception exception) { throw new RuntimeException(exception); }
                }));
            }
            start.countDown();
            for (var future : futures) future.get(10, TimeUnit.SECONDS);
        }
        assertThat(maxConcurrent.get()).isEqualTo(1);
        assertThat(first.messages).hasSize(20);
        assertThat(second.messages).hasSize(20);
        for (int i = 0; i < 20; i++) {
            assertThat(json.readTree(first.messages.get(i)).path("payload").path("revision").asInt()).isEqualTo(i + 1);
            assertThat(json.readTree(second.messages.get(i)).path("payload").path("revision").asInt()).isEqualTo(i + 1);
        }
    }

    private Peer connect(String id, long playerId) throws Exception {
        Peer peer = peer(id, playerId);
        handler.afterConnectionEstablished(peer.socket);
        clearInvocations(auth);
        return peer;
    }

    @Test
    void committedDeathReachesEveryBoundTabBeforeCleanupWithoutRevalidatingDeletedAccount() throws Exception {
        Peer first = connect("death-a", 42);
        Peer second = connect("death-b", 42);
        Peer observer = connect("alive", 77);
        when(battles.action(eq(42L), any())).thenAnswer(call -> {
            doThrow(new BusinessException(40100, "账号已删除")).when(auth).revalidate(any());
            return Map.of("status", "DEFEAT", "accountDeleted", true, "deathSummary", Map.of("daoName", "归尘"));
        });
        doAnswer(call -> {
            assertThat(first.last().path("payload").path("accountDeleted").asBoolean()).isTrue();
            assertThat(second.last().path("payload").path("accountDeleted").asBoolean()).isTrue();
            registry.finishDeath(42);
            return null;
        }).when(battles).afterDeathDelivered(1042, 42);
        text(first, action("last-turn"));
        assertThat(first.messages).hasSize(1);
        assertThat(second.messages).hasSize(1);
        assertThat(observer.messages).isEmpty();
        verify(auth, never()).revalidate(any());
        verify(first.socket).close(new CloseStatus(4410, "PLAYER_DEAD"));
        verify(second.socket).close(new CloseStatus(4410, "PLAYER_DEAD"));
        assertThat(registry.connections(42)).isEmpty();
    }

    private Peer peer(String id, long playerId) throws Exception {
        WebSocketSession socket = mock(WebSocketSession.class);
        WsIdentity identity = new WsIdentity("token-" + id, playerId + 1000, playerId);
        var attributes = new HashMap<String, Object>();
        attributes.put(WsIdentity.ATTRIBUTE, identity);
        when(socket.getId()).thenReturn(id);
        when(socket.getAttributes()).thenReturn(attributes);
        when(socket.isOpen()).thenReturn(true);
        var messages = new CopyOnWriteArrayList<String>();
        doAnswer(invocation -> {
            messages.add(((TextMessage) invocation.getArgument(0)).getPayload());
            return null;
        }).when(socket).sendMessage(any());
        return new Peer(socket, identity, messages);
    }

    private void text(Peer peer, String value) throws Exception { handler.handleMessage(peer.socket, new TextMessage(value)); }

    private static String action(String reqId) {
        return "{\"type\":\"BATTLE_ACTION\",\"reqId\":\"" + reqId
                + "\",\"payload\":{\"battleId\":\"battle-42\",\"actionType\":\"ATTACK\",\"expectedRevision\":0}}";
    }

    private void assertError(Peer peer, int code, String reqId) throws Exception {
        JsonNode result = peer.last();
        assertThat(result.path("type").asText()).isEqualTo("ERROR");
        assertThat(result.path("payload").path("code").asInt()).isEqualTo(code);
        if (reqId == null) {
            assertThat(result.path("reqId").isNull()).isTrue();
            assertThat(result.path("payload").path("reqId").isNull()).isTrue();
        } else {
            assertThat(result.path("reqId").asText()).isEqualTo(reqId);
            assertThat(result.path("payload").path("reqId").asText()).isEqualTo(reqId);
        }
    }

    private record Peer(WebSocketSession socket, WsIdentity identity, List<String> messages) {
        JsonNode last() throws Exception { return new ObjectMapper().readTree(messages.getLast()); }
    }
}
