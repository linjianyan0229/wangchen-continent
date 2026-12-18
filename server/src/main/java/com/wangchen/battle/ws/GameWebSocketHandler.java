package com.wangchen.battle.ws;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.wangchen.common.BusinessException;
import java.io.IOException;
import java.util.stream.IntStream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@Component
public class GameWebSocketHandler extends TextWebSocketHandler {
    static final int MAX_TEXT_BYTES = 16 * 1024;
    private final BattleActionHandler battles;
    private final WsAuthenticator authenticator;
    private final OnlineSessionRegistry sessions;
    private final ObjectReader reader;
    private CommunitySocketHandler community;
    @Autowired private com.wangchen.raid.SecretRaidManager raids;
    // Bounded stripes order snapshots/actions/broadcasts across this player's tabs.
    private final Object[] playerLocks = IntStream.range(0, 256).mapToObj(i -> new Object()).toArray();

    public GameWebSocketHandler(BattleActionHandler battles, WsAuthenticator authenticator,
                                OnlineSessionRegistry sessions, ObjectMapper json) {
        this.battles = battles;
        this.authenticator = authenticator;
        this.sessions = sessions;
        this.reader = json.copy().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readerFor(JsonNode.class);
    }

    @Autowired(required = false)
    public void setCommunity(CommunitySocketHandler community) { this.community = community; }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        try {
            WsIdentity identity = identity(session);
            synchronized (lock(identity.playerId())) {
                authenticator.received(identity);
                sessions.register(identity, session);
                Object current = battles.current(identity.playerId());
                if (current != null) sessions.send(session, WsEnvelope.of("BATTLE_UPDATE", null, current));
            }
            if (community != null) community.presenceChanged();
        } catch (BusinessException exception) {
            rejectAndClose(session, null, exception.getCode(), exception.getMessage(), CloseStatus.POLICY_VIOLATION);
        } catch (Exception exception) {
            rejectAndClose(session, null, 50000, "服务暂时不可用，请稍后重试", CloseStatus.SERVER_ERROR);
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        JsonNode root = null;
        boolean invalidJson = false;
        boolean oversized = message.getPayloadLength() > MAX_TEXT_BYTES;
        if (!oversized) {
            try { root = reader.readTree(message.getPayload()); }
            catch (IOException exception) { invalidJson = true; }
        }
        String reqId = requestId(root);
        WsIdentity identity;
        try {
            identity = identity(session);
        } catch (BusinessException exception) {
            sessions.close(session, CloseStatus.POLICY_VIOLATION);
            return;
        }
        try {
            synchronized (lock(identity.playerId())) {
                try {
                    authenticator.received(identity);
                } catch (BusinessException exception) {
                    rejectAndClose(session, reqId, exception.getCode(), exception.getMessage(), CloseStatus.POLICY_VIOLATION);
                    return;
                } catch (RuntimeException exception) {
                    rejectAndClose(session, reqId, 50000, "服务暂时不可用，请稍后重试", CloseStatus.SERVER_ERROR);
                    return;
                }
                if (oversized) {
                    sessions.send(session, WsEnvelope.error(reqId, 41300, "消息超过大小限制"));
                    sessions.close(session, CloseStatus.TOO_BIG_TO_PROCESS);
                    return;
                }
                if (invalidJson || root == null || !root.isObject()) throw badRequest("消息必须是单个 JSON 对象");
                JsonNode suppliedId = root.get("reqId");
                if (suppliedId != null && !suppliedId.isNull() && reqId == null) {
                    throw badRequest("reqId 必须是不超过 128 字的字符串");
                }
                JsonNode type = root.get("type");
                if (type == null || !type.isTextual()) throw badRequest("缺少消息 type");
                switch (type.textValue()) {
                    case "PING" -> sessions.send(session, WsEnvelope.of("PONG", reqId, null));
                    case "CHAT_SEND" -> {
                        if (community == null) throw badRequest("不支持的消息类型");
                        community.send(identity.playerId(), root.get("payload"), reqId);
                    }
                    case "RAID_ACTION" -> {
                        if (!root.path("payload").isObject()) throw badRequest("缺少远征指令");
                        raids.action(identity.playerId(),root.path("payload"));
                    }
                    case "BATTLE_ACTION" -> {
                        JsonNode payload = root.get("payload");
                        if (payload == null || !payload.isObject()) throw badRequest("payload 必须是对象");
                        JsonNode revision = payload.get("expectedRevision");
                        if (revision == null || !revision.isIntegralNumber() || !revision.canConvertToLong()
                                || revision.longValue() < 0) {
                            throw badRequest("expectedRevision 必须是非负的 64 位整数");
                        }
                        Object result = battles.action(identity.playerId(), payload);
                        boolean deleted = result instanceof java.util.Map<?, ?> state
                                && Boolean.TRUE.equals(state.get("accountDeleted"));
                        if (deleted) {
                            try {
                                TextMessage frame = sessions.encode(WsEnvelope.of("BATTLE_UPDATE", reqId, result));
                                // Already-bound identities get exactly the committed terminal frame.
                                // Revalidation now would reject their just-deleted database row.
                                for (WebSocketSession target : sessions.connections(identity.playerId())) sessions.send(target, frame);
                            } finally { battles.afterDeathDelivered(identity.userId(), identity.playerId()); }
                        } else broadcast(identity.playerId(), WsEnvelope.of("BATTLE_UPDATE", reqId, result));
                    }
                    default -> throw badRequest("不支持的消息类型");
                }
            }
        } catch (BusinessException exception) {
            fail(session, reqId, exception);
        } catch (Exception exception) {
            // Never expose exception messages, tokens, SQL or battle internals to the client.
            sessions.send(session, WsEnvelope.error(reqId, 50000, "服务暂时不可用，请稍后重试"));
        }
    }

    private void broadcast(long playerId, WsEnvelope envelope) throws Exception {
        // Build the snapshot frame once; each connection failure is isolated below.
        TextMessage frame = sessions.encode(envelope);
        for (WebSocketSession target : sessions.connections(playerId)) {
            try {
                authenticator.revalidate(identity(target));
                sessions.send(target, frame);
            } catch (BusinessException exception) {
                rejectAndClose(target, envelope.reqId(), exception.getCode(), exception.getMessage(), CloseStatus.POLICY_VIOLATION);
            } catch (Exception exception) {
                rejectAndClose(target, envelope.reqId(), 50000, "服务暂时不可用，请稍后重试", CloseStatus.SERVER_ERROR);
            }
        }
    }

    private void rejectAndClose(WebSocketSession session, String reqId, int code, String message, CloseStatus status) {
        try {
            sessions.send(session, WsEnvelope.error(reqId, code, message));
        } catch (Exception ignored) {
            // An error response may also fail; it must never abort the remaining recipients.
        } finally {
            sessions.close(session, status);
        }
    }

    private void fail(WebSocketSession session, String reqId, BusinessException exception) throws Exception {
        sessions.send(session, WsEnvelope.error(reqId, exception.getCode(), exception.getMessage()));
    }

    private static WsIdentity identity(WebSocketSession session) {
        Object bound = session.getAttributes().get(WsIdentity.ATTRIBUTE);
        if (!(bound instanceof WsIdentity identity)) throw new BusinessException(40100, "连接未经鉴权");
        return identity;
    }

    private Object lock(long playerId) { return playerLocks[Math.floorMod(Long.hashCode(playerId), playerLocks.length)]; }

    private static String requestId(JsonNode root) {
        JsonNode id = root == null ? null : root.get("reqId");
        return id != null && id.isTextual() && id.textValue().length() <= 128 ? id.textValue() : null;
    }

    private static BusinessException badRequest(String message) { return new BusinessException(40000, message); }

    @Override
    protected void handleBinaryMessage(WebSocketSession session, BinaryMessage message) {
        try {
            authenticator.received(identity(session));
            sessions.send(session, WsEnvelope.error(null, 40000, "仅支持 JSON 文本消息"));
            sessions.close(session, CloseStatus.NOT_ACCEPTABLE);
        } catch (BusinessException exception) {
            try { fail(session, null, exception); }
            catch (Exception ignored) { sessions.close(session, CloseStatus.SERVER_ERROR); }
            sessions.close(session, CloseStatus.POLICY_VIOLATION);
        } catch (Exception exception) {
            sessions.close(session, CloseStatus.SERVER_ERROR);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessions.remove(session);
        if (community != null) community.presenceChanged();
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        sessions.close(session, CloseStatus.SERVER_ERROR);
        if (community != null) community.presenceChanged();
    }
}
