package com.wangchen.chat;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;

public final class ChatMessagePersistence {
    private ChatMessagePersistence() { }

    static ChatMessage insert(JdbcTemplate jdbc, String channel, Long senderId,
                              String senderName, String content, Instant now) {
        if (!"WORLD".equals(channel) && !"SYSTEM".equals(channel)) throw new IllegalArgumentException("缺少频道目标");
        return save(jdbc, channel, null, senderId, senderName, content, now);
    }

    public static ChatMessage sect(JdbcTemplate jdbc, long sectId, Long senderId,
                                   String senderName, String content, Instant now) {
        if (sectId <= 0) throw new IllegalArgumentException("宗门 ID 无效");
        return save(jdbc, "SECT", sectId, senderId, senderName, ChatContent.validate(content), now);
    }

    private static ChatMessage save(JdbcTemplate jdbc, String channel, Long targetId, Long senderId,
                                    String senderName, String content, Instant now) {
        ChatMessage message = jdbc.queryForObject("""
                INSERT INTO chat_messages (channel, target_id, sender_id, sender_name, content, created_at)
                VALUES (?, ?, ?, ?, ?, ?)
                RETURNING id, channel, sender_id, sender_name, content, created_at, target_id
                """, ChatMessagePersistence::read, channel, targetId, senderId, senderName, content, Timestamp.from(now));
        if (message == null) throw new IllegalStateException("Chat INSERT did not return its saved message");
        return message;
    }

    static ChatMessage read(ResultSet rs, int row) throws SQLException {
        return new ChatMessage(rs.getLong("id"), rs.getString("channel"),
                rs.getObject("sender_id", Long.class), rs.getString("sender_name"),
                rs.getString("content"), rs.getTimestamp("created_at").toInstant(), rs.getObject("target_id", Long.class));
    }
}
