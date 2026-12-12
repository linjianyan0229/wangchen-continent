package com.wangchen.sect;

import com.wangchen.battle.ws.CommunitySocketHandler;
import com.wangchen.battle.ws.WsEnvelope;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class SectNotifications {
    private final JdbcTemplate jdbc;
    private final CommunitySocketHandler sockets;
    public SectNotifications(JdbcTemplate jdbc, CommunitySocketHandler sockets) {
        this.jdbc = jdbc; this.sockets = sockets;
    }
    private Set<Long> members(long id) {
        return new HashSet<>(jdbc.queryForList("SELECT player_id FROM sect_members WHERE sect_id=?", Long.class, id));
    }
    @TransactionalEventListener
    public void update(SectSupport.Update event) {
        var targets = members(event.sectId());
        for (long id : event.extraPlayerIds()) targets.add(id);
        var frame = WsEnvelope.of("SECT_UPDATE", null, Map.of("sectId", event.sectId(), "reason", event.reason()));
        targets.forEach(id -> sockets.sendTo(id, frame));
    }
    @TransactionalEventListener
    public void announce(SectSupport.Announcement event) {
        var frame = WsEnvelope.of("CHAT_MSG", null, event.message());
        members(event.sectId()).forEach(id -> sockets.sendTo(id, frame));
    }
}
