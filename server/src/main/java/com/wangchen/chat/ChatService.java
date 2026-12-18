package com.wangchen.chat;

import com.fasterxml.jackson.databind.JsonNode;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.moderation.ContentModerationService;
import com.wangchen.moderation.ModerationScene;
import com.wangchen.player.PlayerAccess;
import com.wangchen.player.PlayerEntity;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ChatService {
    private final ContentModerationService moderation;
    private final PlayerAccess access;
    private final JdbcTemplate jdbc;
    private final TimeProvider time;

    public ChatService(PlayerAccess access, JdbcTemplate jdbc, TimeProvider time) {
        this(access, jdbc, time,
                new ContentModerationService(jdbc, time));
    }

    @Autowired
    public ChatService(PlayerAccess access, JdbcTemplate jdbc, TimeProvider time,
                       ContentModerationService moderation) {
        this.moderation = moderation;
        this.access = access;
        this.jdbc = jdbc;
        this.time = time;
    }

    /** playerId comes from the authenticated socket identity, never from the supplied payload. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ChatMessage send(long playerId, JsonNode payload) {
        PlayerEntity player = access.lockPlayer(playerId);
        requireActiveUser(player.getUserId());
        String channel = payload == null ? null : payload.path("channel").textValue();
        boolean sect = "SECT".equals(channel);
        boolean team = "TEAM".equals(channel);
        if (!sect && !team && !"WORLD".equals(channel)) {
            throw new BusinessException(40000, "当前仅开放世界、队伍与宗门频道发言");
        }
        Long group = team ? Long.valueOf(requireTeam(playerId)) : sect ? Long.valueOf(requireSect(playerId)) : null;
        if (!payload.path("content").isTextual()) {
            throw new BusinessException(40000, "聊天内容必须为字符串");
        }
        String content = ChatContent.validate(payload.path("content").textValue());
        moderation.check(player.getUserId(), player.getId(),
                team ? ModerationScene.TEAM_CHAT : sect ? ModerationScene.SECT_CHAT : ModerationScene.WORLD_CHAT, content);
        // The player row serializes all connections; this separate READ_COMMITTED query
        // sees any preceding sender transaction after waiting for that row lock.
        List<Instant> latest = jdbc.query("""
                SELECT created_at FROM chat_messages
                WHERE sender_id = ? AND channel = ?
                ORDER BY created_at DESC, id DESC LIMIT 1
                """, (rs, row) -> rs.getTimestamp("created_at").toInstant(), player.getId(), channel);
        Instant now = time.now();
        if (!latest.isEmpty() && now.isBefore(latest.getFirst().plusMillis(1500))) {
            throw new BusinessException(42900, "发言过于频繁，请间隔 1.5 秒后重试");
        }
        if (group != null) return ChatMessagePersistence.save(jdbc, channel, group, player.getId(), player.getDaoName(), content, now);
        return ChatMessagePersistence.insert(jdbc, "WORLD", player.getId(), player.getDaoName(), content, now);
    }

    /** Returns the latest page strictly before beforeId, in ascending ID order. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public List<ChatMessage> history(String channel, int limit, Long beforeId) {
        PlayerEntity player = access.lockCurrent();
        boolean sect = "SECT".equals(channel);
        boolean team = "TEAM".equals(channel);
        if (!sect && !team && !"WORLD".equals(channel) && !"SYSTEM".equals(channel)) {
            throw new BusinessException(40000, "当前仅开放世界、队伍、宗门与系统频道历史");
        }
        if (limit < 1 || limit > 100) throw new BusinessException(40000, "历史消息条数须为 1 至 100");
        if (beforeId != null && beforeId <= 0) throw new BusinessException(40000, "历史消息游标须为正整数");
        String sql = """
                SELECT id, channel, sender_id, sender_name, content, created_at, target_id
                FROM chat_messages WHERE channel = ?
                """;
        List<Object> args = new ArrayList<>();
        args.add(channel);
        if (sect || team) {
            sql += " AND target_id = ?";
            args.add(team ? requireTeam(player.getId()) : requireSect(player.getId()));
        } else {
            sql += " AND target_id IS NULL";
        }
        if (beforeId != null) {
            sql += " AND id < ?";
            args.add(beforeId);
        }
        args.add(limit);
        List<ChatMessage> page = jdbc.query(sql + " ORDER BY id DESC LIMIT ?", ChatMessagePersistence::read, args.toArray());
        List<ChatMessage> ascending = new ArrayList<>(page);
        Collections.reverse(ascending);
        return List.copyOf(ascending);
    }

    // The display-only players.sect_name and any client-provided target are not authorization.
    private long requireTeam(long id) {
        var teams = jdbc.queryForList("""
                SELECT m.team_id FROM secret_team_members m JOIN secret_teams t ON t.id=m.team_id
                WHERE m.player_id=? AND t.status IN ('OPEN','IN_RAID') FOR SHARE OF m
                """, Long.class, id);
        if (teams.isEmpty()) throw new BusinessException(40000, "尚未加入秘境队伍");
        return teams.getFirst();
    }

    private long requireSect(long playerId) {
        List<Long> ids = jdbc.queryForList("SELECT sect_id FROM sect_members WHERE player_id = ? FOR SHARE",
                Long.class, playerId);
        if (ids.isEmpty()) throw new BusinessException(40000, "尚未加入宗门");
        return ids.getFirst();
    }

    private void requireActiveUser(long userId) {
        List<Integer> statuses = jdbc.queryForList("SELECT status FROM users WHERE id = ?", Integer.class, userId);
        if (statuses.isEmpty()) throw new BusinessException(40100, "账号不存在，请重新登录");
        if (!Integer.valueOf(1).equals(statuses.getFirst())) {
            throw new BusinessException(40300, "账号已停用");
        }
    }
}
