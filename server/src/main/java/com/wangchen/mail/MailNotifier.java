package com.wangchen.mail;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.battle.ws.OnlineSessionRegistry;
import com.wangchen.battle.ws.WsEnvelope;
import com.wangchen.common.TimeProvider;
import java.io.IOException;
import java.sql.Timestamp;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.TextMessage;

@Component
public class MailNotifier {
    private static final Logger log = LoggerFactory.getLogger(MailNotifier.class);
    private final OnlineSessionRegistry sockets;
    private final MailService mail;
    private final TimeProvider time;
    private final ObjectMapper json;

    public MailNotifier(OnlineSessionRegistry sockets, MailService mail, TimeProvider time, ObjectMapper json) {
        this.sockets = sockets;
        this.mail = mail;
        this.time = time;
        this.json = json;
    }

    @TransactionalEventListener
    public void afterCommit(MailService.Created event) throws JsonProcessingException {
        var sessions = sockets.connections(event.playerId());
        if (sessions.isEmpty() || sockets.isDying(event.playerId())) return;
        var counts = mail.counts(event.playerId(), Timestamp.from(time.now()));
        var payload = Map.of("unreadCount", counts.unreadCount(), "unclaimedCount", counts.unclaimedCount(),
                "latestTitle", event.title());
        var message = new TextMessage(json.writeValueAsString(WsEnvelope.of("MAIL_NOTIFY", null, payload)));
        for (var session : sessions) {
            try {
                synchronized (session) {
                    if (session.isOpen()) session.sendMessage(message);
                }
            } catch (IOException | RuntimeException e) {
                log.warn("飞书推送失败 playerId={}", event.playerId(), e);
            }
        }
    }
}
