package com.wangchen.battle.ws;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.chat.ChatMessage;
import com.wangchen.chat.ChatService;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.socket.WebSocketSession;

import static org.mockito.Mockito.*;

class CommunitySocketHandlerTest {
    private final OnlineSessionRegistry sessions = mock(OnlineSessionRegistry.class);
    private final WsAuthenticator auth = mock(WsAuthenticator.class);
    private final ChatService chat = mock(ChatService.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final CommunitySocketHandler handler = new CommunitySocketHandler(sessions, auth, chat, jdbc);

    @Test
    void sectTargetsPersistedMembershipAndExcludesDepartedAndDyingPlayers() throws Exception {
        var payload = new ObjectMapper().createObjectNode().put("targetId", 99);
        var message = new ChatMessage(10, "SECT", 1L, "青云", "问道", Instant.EPOCH, 8L);
        when(chat.send(1, payload)).thenReturn(message);
        when(jdbc.queryForList(contains("FROM sect_members"), eq(Long.class), eq(8L))).thenReturn(List.of(1L, 2L, 3L));
        var member = socket(1);
        var departed = socket(2);
        var dying = socket(3);
        when(sessions.isDying(3L)).thenReturn(true);
        when(jdbc.queryForObject(contains("FROM sect_members"), eq(Boolean.class), eq(1L), eq(8L))).thenReturn(true);
        handler.send(1, payload, "req");
        verify(sessions).send(eq(member), argThat((WsEnvelope frame) -> frame.payload() == message && "req".equals(frame.reqId())));
        verify(sessions, never()).send(eq(departed), any(WsEnvelope.class));
        verify(sessions, never()).send(eq(dying), any(WsEnvelope.class));
        verify(sessions, never()).allConnections();
    }

    @Test
    void targetedNotificationValidatesEachTabIncludingRevokedSockets() throws Exception {
        var open = socket(4);
        var revoked = socket(4);
        when(sessions.connections(4)).thenReturn(List.of(open, revoked));
        doNothing().doThrow(new IllegalStateException()).when(auth).revalidate(any());
        var frame = WsEnvelope.of("SECT_UPDATE", null, Map.of("reason", "KICK"));
        handler.sendTo(4, frame);
        verify(sessions).send(open, frame);
        verify(sessions, never()).send(revoked, frame);
        verify(sessions).close(eq(revoked), any());
    }

    private WebSocketSession socket(long id) {
        WebSocketSession socket = mock(WebSocketSession.class);
        when(socket.isOpen()).thenReturn(true);
        when(socket.getAttributes()).thenReturn(Map.of(WsIdentity.ATTRIBUTE, new WsIdentity("token", id, id)));
        when(sessions.connections(id)).thenReturn(List.of(socket));
        return socket;
    }
}
