package com.wangchen.mail;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.item.ItemGrantService;
import com.wangchen.item.ItemGrantService.StoredItem;
import com.wangchen.player.PlayerAccess;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class MailService {
    public enum Type { SYSTEM, MARKET_PROCEEDS, MARKET_RETURN, SECT_NOTICE }
    public record Attachments(long spiritStones, List<StoredItem> items) {
        public Attachments {
            if (spiritStones < 0) throw new IllegalArgumentException("附件灵石不能为负数");
            items = List.copyOf(items);
        }
        boolean empty() { return spiritStones == 0 && items.isEmpty(); }
    }
    public record Mail(long id, Type mailType, String title, String content, Attachments attachments,
                       boolean isRead, boolean isClaimed, Instant expiresAt, Instant createdAt) {}
    public record Inbox(List<Mail> mails, int page, int pageSize, int total, long unreadCount, long unclaimedCount) {}
    public record Result(int affected, long unreadCount, long unclaimedCount) {}
    record Created(long playerId, String title) {}
    record Counts(long unreadCount, long unclaimedCount, long total) {}

    private static final int PAGE_SIZE = 20;
    private static final String PENDING = """
            NOT is_claimed AND ((attachments->>'spiritStones')::bigint > 0
                OR jsonb_array_length(attachments->'items') > 0)
            """;
    private final JdbcTemplate jdbc;
    private final PlayerAccess access;
    private final ItemGrantService grants;
    private final TimeProvider time;
    private final ObjectMapper json;
    private final ApplicationEventPublisher events;

    public MailService(JdbcTemplate jdbc, PlayerAccess access, ItemGrantService grants, TimeProvider time,
                       ObjectMapper json, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.access = access;
        this.grants = grants;
        this.time = time;
        this.json = json;
        this.events = events;
    }

    public void sendNotice(long playerId, String title, String content) {
        send(playerId, Type.SECT_NOTICE, title, content, new Attachments(0, List.of()));
    }

    public long send(long playerId, Type type, String title, String content, Attachments attachments) {
        Instant now = time.now();
        long id = jdbc.queryForObject("""
                INSERT INTO mails(receiver_id, mail_type, title, content, attachments, is_claimed, expires_at, created_at)
                VALUES (?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?) RETURNING id
                """, Long.class, playerId, type.name(), title, content, json.valueToTree(attachments).toString(),
                attachments.empty(), Timestamp.from(now.plus(30, ChronoUnit.DAYS)), Timestamp.from(now));
        events.publishEvent(new Created(playerId, title));
        return id;
    }

    public Inbox list(int page) {
        if (page < 1) throw new BusinessException(400, "页码须为正数");
        long playerId = access.lockCurrent().getId();
        Timestamp now = Timestamp.from(time.now());
        Counts counts = counts(playerId, now);
        List<Mail> mails = page > 100 / PAGE_SIZE ? List.of() : jdbc.query("""
                SELECT * FROM mails WHERE receiver_id = ? AND expires_at > ?
                ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?
                """, this::mapMail, playerId, now, PAGE_SIZE, (page - 1) * PAGE_SIZE);
        return new Inbox(mails, page, PAGE_SIZE, (int) Math.min(100, counts.total()),
                counts.unreadCount(), counts.unclaimedCount());
    }

    public Result read(long id) {
        long playerId = access.lockCurrent().getId();
        int changed = jdbc.update("UPDATE mails SET is_read = TRUE WHERE id = ? AND receiver_id = ? AND expires_at > ?",
                id, playerId, Timestamp.from(time.now()));
        if (changed == 0) throw new BusinessException(404, "飞书不存在或已过期");
        return result(playerId, changed);
    }

    public Result claim(long id) {
        long playerId = access.lockCurrent().getId();
        List<Mail> mails = jdbc.query("SELECT * FROM mails WHERE id = ? AND receiver_id = ? FOR UPDATE",
                this::mapMail, id, playerId);
        if (mails.isEmpty()) throw new BusinessException(404, "飞书不存在");
        Mail mail = mails.getFirst();
        Instant now = time.now();
        if (!mail.expiresAt().isAfter(now)) throw new BusinessException(409, "飞书已过期");
        if (mail.isClaimed() || mail.attachments().empty()) throw new BusinessException(409, "没有可领取的附件");
        credit(playerId, mail, now);
        return result(playerId, 1);
    }

    public Result claimAll() {
        long playerId = access.lockCurrent().getId();
        List<Mail> pending = jdbc.query("SELECT * FROM mails WHERE receiver_id = ? AND expires_at > ? AND "
                + PENDING + " ORDER BY id FOR UPDATE", this::mapMail, playerId, Timestamp.from(time.now()));
        Instant now = time.now();
        int claimed = 0;
        for (Mail mail : pending) {
            if (!mail.expiresAt().isAfter(now)) continue;
            credit(playerId, mail, now);
            claimed++;
        }
        return result(playerId, claimed);
    }

    public Result cleanup() {
        long playerId = access.lockCurrent().getId();
        int changed = jdbc.update("DELETE FROM mails WHERE receiver_id = ? AND is_read AND NOT (" + PENDING + ")", playerId);
        return result(playerId, changed);
    }

    private void credit(long playerId, Mail mail, Instant now) {
        Attachments attachments = mail.attachments();
        if (attachments.spiritStones() > 0) {
            int changed = jdbc.update("""
                    UPDATE players SET spirit_stones = spirit_stones + ?, version = version + 1
                    WHERE id = ? AND spirit_stones <= ?
                    """, attachments.spiritStones(), playerId, Long.MAX_VALUE - attachments.spiritStones());
            if (changed != 1) throw new BusinessException(409, "灵石已达上限");
        }
        for (StoredItem item : attachments.items()) grants.restore(playerId, item, now);
        jdbc.update("UPDATE mails SET is_read = TRUE, is_claimed = TRUE WHERE id = ? AND receiver_id = ?",
                mail.id(), playerId);
        jdbc.update("""
                INSERT INTO economy_logs(player_id, source_type, delta_stones, item_changes, created_at)
                VALUES (?, 'MAIL_CLAIM', ?, CAST(? AS jsonb), ?)
                """, playerId, attachments.spiritStones(), json.valueToTree(attachments.items()).toString(), Timestamp.from(now));
    }

    private Mail mapMail(ResultSet rs, int row) throws SQLException {
        try {
            return new Mail(rs.getLong("id"), Type.valueOf(rs.getString("mail_type")), rs.getString("title"),
                    rs.getString("content"), json.readValue(rs.getString("attachments"), Attachments.class),
                    rs.getBoolean("is_read"), rs.getBoolean("is_claimed"), rs.getTimestamp("expires_at").toInstant(),
                    rs.getTimestamp("created_at").toInstant());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("飞书附件数据无效", e);
        }
    }

    private Result result(long playerId, int affected) {
        Counts counts = counts(playerId, Timestamp.from(time.now()));
        return new Result(affected, counts.unreadCount(), counts.unclaimedCount());
    }

    Counts counts(long playerId, Timestamp now) {
        return jdbc.queryForObject("""
                SELECT count(*) FILTER (WHERE NOT is_read), count(*) FILTER (WHERE %s), count(*)
                FROM mails WHERE receiver_id = ? AND expires_at > ?
                """.formatted(PENDING), (rs, row) -> new Counts(rs.getLong(1), rs.getLong(2), rs.getLong(3)), playerId, now);
    }
}
