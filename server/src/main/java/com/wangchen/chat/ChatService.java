package com.wangchen.chat;

import com.fasterxml.jackson.databind.JsonNode;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.player.PlayerAccess;
import com.wangchen.player.PlayerEntity;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ChatService {
    private final PlayerAccess access;
    private final JdbcTemplate jdbc;
    private final TimeProvider time;

    public ChatService(PlayerAccess access, JdbcTemplate jdbc, TimeProvider time) {
        this.access = access;
        this.jdbc = jdbc;
        this.time = time;
    }

    /** playerId comes from the authenticated socket identity, never from the supplied payload. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ChatMessage send(long playerId, JsonNode payload) {
        PlayerEntity player = access.lockPlayer(playerId);
        requireActiveUser(player.getUserId());
        if (payload == null || !payload.isObject() || !payload.path("channel").isTextual()
                || !"WORLD".equals(payload.path("channel").textValue())) {
            throw new BusinessException(40000, "当前仅开放世界频道发言");
        }
        if (!payload.path("content").isTextual()) {
            throw new BusinessException(40000, "聊天内容必须为字符串");
        }
        String content = ChatContent.validate(payload.path("content").textValue());
        // The player row serializes all connections; this separate READ_COMMITTED query
        // sees any preceding sender transaction after waiting for that row lock.
        List<Instant> latest = jdbc.query("""
                SELECT created_at FROM chat_messages
                WHERE sender_id = ? AND channel = 'WORLD'
                ORDER BY created_at DESC, id DESC LIMIT 1
                """, (rs, row) -> rs.getTimestamp("created_at").toInstant(), player.getId());
        Instant now = time.now();
        if (!latest.isEmpty() && now.isBefore(latest.getFirst().plusMillis(1500))) {
            throw new BusinessException(42900, "发言过于频繁，请间隔 1.5 秒后重试");
        }
        return ChatMessagePersistence.insert(jdbc, "WORLD", player.getId(), player.getDaoName(), content, now);
    }

    /** Returns the latest page strictly before beforeId, in ascending ID order. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public List<ChatMessage> history(String channel, int limit, Long beforeId) {
        access.lockCurrent();
        if (!"WORLD".equals(channel) && !"SYSTEM".equals(channel)) {
            throw new BusinessException(40000, "当前仅开放世界与系统频道历史");
        }
        if (limit < 1 || limit > 100) throw new BusinessException(40000, "历史消息条数须为 1 至 100");
        if (beforeId != null && beforeId <= 0) throw new BusinessException(40000, "历史消息游标须为正整数");
        String sql = """
                SELECT id, channel, sender_id, sender_name, content, created_at
                FROM chat_messages WHERE channel = ? AND target_id IS NULL
                """;
        List<ChatMessage> page = beforeId == null
                ? jdbc.query(sql + " ORDER BY id DESC LIMIT ?", ChatMessagePersistence::read, channel, limit)
                : jdbc.query(sql + " AND id < ? ORDER BY id DESC LIMIT ?",
                        ChatMessagePersistence::read, channel, beforeId, limit);
        List<ChatMessage> ascending = new ArrayList<>(page);
        Collections.reverse(ascending);
        return List.copyOf(ascending);
    }

    private void requireActiveUser(long userId) {
        List<Integer> statuses = jdbc.queryForList("SELECT status FROM users WHERE id = ?", Integer.class, userId);
        if (statuses.isEmpty()) throw new BusinessException(40100, "账号不存在，请重新登录");
        if (!Integer.valueOf(1).equals(statuses.getFirst())) {
            throw new BusinessException(40300, "账号已停用");
        }
    }
}
