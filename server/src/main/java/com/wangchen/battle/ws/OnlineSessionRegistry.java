package com.wangchen.battle.ws;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;

@Component
public class OnlineSessionRegistry {
    private final ConcurrentHashMap<Long, ConcurrentHashMap<String, WebSocketSession>> players =
            new ConcurrentHashMap<>();
    private final ObjectMapper json;
    private final java.util.Set<Long> dying = ConcurrentHashMap.newKeySet();

    public OnlineSessionRegistry(ObjectMapper json) { this.json = json; }

    public void beginDeath(long playerId) { dying.add(playerId); }
    public void cancelDeath(long playerId) { dying.remove(playerId); }
    public boolean isDying(long playerId) { return dying.contains(playerId); }
    public void finishDeath(long playerId) {
        for (WebSocketSession socket : connections(playerId)) close(socket, new CloseStatus(4410, "PLAYER_DEAD"));
        dying.remove(playerId);
    }

    /** Send only to already-bound sockets after commit, before their identity is revoked. */
    public void sendDeathSnapshot(long playerId, Object snapshot) {
        try {
            TextMessage frame = encode(WsEnvelope.of("BATTLE_UPDATE", null, snapshot));
            for (WebSocketSession target : connections(playerId)) send(target, frame);
        } catch (JsonProcessingException error) {
            org.slf4j.LoggerFactory.getLogger(getClass()).warn("无法编码陨落终章 playerId={}", playerId, error);
        }
    }

    void register(WsIdentity identity, WebSocketSession session) {
        session.setTextMessageSizeLimit(GameWebSocketHandler.MAX_TEXT_BYTES);
        WebSocketSession safe = new ConcurrentWebSocketSessionDecorator(session, 10_000, 256 * 1024);
        players.compute(identity.playerId(), (id, sessions) -> {
            if (sessions == null) sessions = new ConcurrentHashMap<>();
            sessions.put(session.getId(), safe);
            return sessions;
        });
    }

    public List<WebSocketSession> connections(long playerId) {
        var sessions = players.get(playerId);
        return sessions == null ? List.of() : List.copyOf(sessions.values());
    }

    List<WebSocketSession> allConnections() {
        return players.values().stream().flatMap(group -> group.values().stream()).toList();
    }

    List<Long> playerIds() { return players.keySet().stream().sorted().toList(); }

    void remove(WebSocketSession session) {
        Object attribute = session.getAttributes().get(WsIdentity.ATTRIBUTE);
        if (!(attribute instanceof WsIdentity identity)) return;
        players.computeIfPresent(identity.playerId(), (id, sessions) -> {
            sessions.remove(session.getId());
            return sessions.isEmpty() ? null : sessions;
        });
    }

    void send(WebSocketSession session, WsEnvelope envelope) throws JsonProcessingException {
        send(session, encode(envelope));
    }

    TextMessage encode(WsEnvelope envelope) throws JsonProcessingException {
        return new TextMessage(json.writeValueAsString(envelope));
    }

    void send(WebSocketSession session, TextMessage message) {
        try {
            Object attribute = session.getAttributes().get(WsIdentity.ATTRIBUTE);
            if (!(attribute instanceof WsIdentity identity)) return;
            var sessions = players.get(identity.playerId());
            WebSocketSession safe = sessions == null ? null : sessions.get(session.getId());
            if (safe == null) return;
            if (!safe.isOpen()) {
                remove(session);
                return;
            }
            // Serialize transport writes too: a terminal frame must finish before close.
            synchronized (safe) { safe.sendMessage(message); }
        } catch (IOException | RuntimeException exception) {
            close(session, CloseStatus.SERVER_ERROR);
        }
    }

    void close(WebSocketSession session, CloseStatus status) {
        remove(session);
        try {
            session.close(status);
        } catch (IOException | RuntimeException ignored) {
            // Removal must complete even if the transport is already broken.
        }
    }
}
