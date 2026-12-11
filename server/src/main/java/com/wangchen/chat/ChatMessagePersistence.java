package com.wangchen.chat;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;

final class ChatMessagePersistence {
    private ChatMessagePersistence() { }

    static ChatMessage insert(JdbcTemplate jdbc, String channel, Long senderId,
                              String senderName, String content, Instant now) {
        ChatMessage message = jdbc.queryForObject("""
                INSERT INTO chat_messages (channel, target_id, sender_id, sender_name, content, created_at)
                VALUES (?, NULL, ?, ?, ?, ?)
                RETURNING id, channel, sender_id, sender_name, content, created_at
                """, ChatMessagePersistence::read, channel, senderId, senderName, content, Timestamp.from(now));
        if (message == null) throw new IllegalStateException("Chat INSERT did not return its saved message");
        return message;
    }

    static ChatMessage read(ResultSet rs, int row) throws SQLException {
        return new ChatMessage(rs.getLong("id"), rs.getString("channel"),
                rs.getObject("sender_id", Long.class), rs.getString("sender_name"),
                rs.getString("content"), rs.getTimestamp("created_at").toInstant());
    }
}
