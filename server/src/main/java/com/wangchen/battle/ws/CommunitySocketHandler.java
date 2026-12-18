package com.wangchen.battle.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.wangchen.chat.ChatMessage;
import com.wangchen.chat.ChatService;
import com.wangchen.chat.SystemMessageCreated;
import com.wangchen.common.BusinessException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

/** Community delivery never takes a battle/player lock or writes in an after-commit callback. */
@Component
public class CommunitySocketHandler {
    private static final Logger log = LoggerFactory.getLogger(CommunitySocketHandler.class);
    private final OnlineSessionRegistry sessions;
    private final WsAuthenticator authenticator;
    private final ChatService chat;
    private final JdbcTemplate jdbc;
    private List<OnlinePlayer> lastPresence = List.of();

    public CommunitySocketHandler(OnlineSessionRegistry sessions, WsAuthenticator authenticator,
                                  ChatService chat, JdbcTemplate jdbc) {
        this.sessions = sessions; this.authenticator = authenticator; this.chat = chat; this.jdbc = jdbc;
    }

    void send(long playerId, JsonNode payload, String reqId) {
        // ChatService's transaction has committed before any recipient sees this frame.
        var message = chat.send(playerId, payload);
        WsEnvelope frame = WsEnvelope.of("CHAT_MSG", reqId, message);
        if ("WORLD".equals(message.channel())) {
            broadcast(frame);
        } else if ("TEAM".equals(message.channel()) && message.targetId() != null) {
            var teamFrame = WsEnvelope.of("CHAT_MESSAGE", reqId, message);
            for (long id : jdbc.queryForList("SELECT player_id FROM secret_team_members WHERE team_id=?", Long.class, message.targetId()))
                sendTo(id, teamFrame);
        } else if ("SECT".equals(message.channel()) && message.targetId() != null) {
            try {
                List<Long> members = jdbc.queryForList("SELECT player_id FROM sect_members WHERE sect_id = ?",
                        Long.class, message.targetId());
                for (long member : members) sendTo(member, frame);
            } catch (RuntimeException error) {
                log.warn("宗门传音暂时无法推送：sectId={}", message.targetId());
            }
        }
    }

    /** Deliver to all valid tabs of exactly one player. A sect frame must still belong
     * to this player even if a queued notification outlived a kick or transfer. */
    public void sendTo(long playerId, WsEnvelope envelope) {
        try {
            for (WebSocketSession socket : sessions.connections(playerId)) {
                if (!valid(socket)) continue;
                if (envelope.payload() instanceof ChatMessage message && "SECT".equals(message.channel())) {
                    if (message.targetId() == null || !Boolean.TRUE.equals(jdbc.queryForObject(
                            "SELECT EXISTS (SELECT 1 FROM sect_members WHERE player_id = ? AND sect_id = ?)",
                            Boolean.class, playerId, message.targetId()))) continue;
                }
                if (envelope.payload() instanceof ChatMessage message && "TEAM".equals(message.channel()) &&
                        !Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM secret_team_members WHERE player_id=? AND team_id=?)",
                                Boolean.class, playerId, message.targetId()))) continue;
                sessions.send(socket, envelope);
            }
        } catch (Exception error) {
            log.warn("定向消息暂时无法推送：playerId={} type={}", playerId, envelope.type());
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onSystemMessage(SystemMessageCreated event) {
        broadcast(WsEnvelope.of("SYSTEM_BROADCAST", null, event.message()));
        presenceChanged();
    }

    @EventListener
    public void onIdentityChanged(OnlineIdentityChanged event) { presenceChanged(); }

    public OnlineList online() {
        prune();
        List<Long> ids = sessions.playerIds();
        if (ids.isEmpty()) return new OnlineList(0, List.of());
        String slots = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        List<OnlinePlayer> players = jdbc.query("""
                SELECT p.id, p.dao_name, p.avatar_code, p.realm_code, p.realm_order,
                  COALESCE(NULLIF(p.flags->>'exploreRegionCode',''),p.idle_region_code) AS region_code
                FROM players p JOIN users u ON u.id=p.user_id
                WHERE u.status=1 AND p.id IN (
                """ + slots + ") ORDER BY p.id", (rs, row) -> new OnlinePlayer(rs.getLong("id"),
                rs.getString("dao_name"), rs.getString("avatar_code"), rs.getString("realm_code"),
                rs.getInt("realm_order"), rs.getString("region_code")), ids.toArray());
        return new OnlineList(players.size(), players);
    }

    public synchronized void presenceChanged() { refreshPresence(true); }

    /** Also clears revoked/disabled/expired sockets that have stopped sending heartbeats. */
    @Scheduled(fixedDelay = 5000)
    public synchronized void refreshPresence() { refreshPresence(false); }

    private void refreshPresence(boolean force) {
        try {
            OnlineList current = online();
            if (force || !current.players().equals(lastPresence)) {
                lastPresence = current.players();
                broadcast(WsEnvelope.of("ONLINE_LIST", null, current));
            }
        } catch (RuntimeException error) { log.warn("在线名单暂时无法更新"); }
    }

    private void prune() {
        for (WebSocketSession socket : sessions.allConnections()) valid(socket);
    }

    private boolean valid(WebSocketSession socket) {
        if (!socket.isOpen()) { sessions.remove(socket); return false; }
        try {
            Object bound = socket.getAttributes().get(WsIdentity.ATTRIBUTE);
            if (!(bound instanceof WsIdentity identity)) { sessions.close(socket, CloseStatus.POLICY_VIOLATION); return false; }
            // The death transaction/terminal delivery owns this connection until its final frame.
            if (sessions.isDying(identity.playerId())) return false;
            authenticator.revalidate(identity);
            return true;
        } catch (BusinessException error) {
            Object bound = socket.getAttributes().get(WsIdentity.ATTRIBUTE);
            if (bound instanceof WsIdentity identity && sessions.isDying(identity.playerId())) return false;
            try { sessions.send(socket, WsEnvelope.error(null, error.getCode(), error.getMessage())); }
            catch (Exception ignored) { }
            sessions.close(socket, CloseStatus.POLICY_VIOLATION);
        } catch (RuntimeException error) { sessions.close(socket, CloseStatus.SERVER_ERROR); }
        return false;
    }

    private void broadcast(WsEnvelope envelope) {
        try {
            TextMessage frame = sessions.encode(envelope);
            for (WebSocketSession socket : sessions.allConnections()) if (valid(socket)) sessions.send(socket, frame);
        } catch (Exception error) {
            // Delivery failure cannot turn an already committed mutation into a reported rollback.
            log.warn("社区消息暂时无法推送：{}", envelope.type());
        }
    }

    public record OnlinePlayer(long playerId, String daoName, String avatarCode,
                               String realmCode, int realmOrder, String regionCode) {}
    public record OnlineList(int count, List<OnlinePlayer> players) {}
}
