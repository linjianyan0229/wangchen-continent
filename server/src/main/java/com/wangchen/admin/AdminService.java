package com.wangchen.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.wangchen.chat.ChatMessage;
import com.wangchen.chat.SystemMessageService;
import com.wangchen.common.BusinessException;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.moderation.ContentModerationService;
import com.wangchen.moderation.ModerationScene;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminService {
    private static final Logger log = LoggerFactory.getLogger(AdminService.class);
    private final JdbcTemplate jdbc;
    private final GameDataRegistry data;
    private final ContentModerationService moderation;
    private final SystemMessageService messages;

    public AdminService(JdbcTemplate jdbc, GameDataRegistry data, ContentModerationService moderation,
                        SystemMessageService messages) {
        this.jdbc = jdbc;
        this.data = data;
        this.moderation = moderation;
        this.messages = messages;
    }

    public record UserSummary(long uid, String account, String role, boolean enabled, Instant createdAt,
                              String daoName, String realm) {}
    public record UserPage(List<UserSummary> users, long total, int page, int size) {}

    private static final String USERS = """
            FROM users u LEFT JOIN players p ON p.user_id = u.id
            WHERE ? = '' OR u.id::text = ?
               OR (u.linyan_game_id IS NULL AND strpos(lower(u.username), lower(?)) > 0)
               OR strpos(lower(p.dao_name), lower(?)) > 0
            """;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public UserPage users(String query, int page, int size) {
        if (page < 1 || size < 1 || size > 100) throw new BusinessException(400, "页码须为正数，每页限 1 至 100 条");
        if (query.codePointCount(0, query.length()) > 64 || query.codePoints().anyMatch(Character::isISOControl))
            throw new BusinessException(400, "搜索词最多 64 字，不能包含控制字符");
        String term = query.strip();
        long total = jdbc.queryForObject("SELECT count(*) " + USERS, Long.class, term, term, term, term);
        var snapshot = data.readView();
        var rows = jdbc.query("""
                SELECT u.id, CASE WHEN u.linyan_game_id IS NULL THEN u.username ELSE '平台用户' END AS account,
                       u.role, u.status, u.created_at, p.dao_name, p.realm_code
                """ + USERS + " ORDER BY u.id DESC LIMIT ? OFFSET ?", (rs, row) -> {
            String realm = rs.getString("realm_code");
            return new UserSummary(rs.getLong("id"), rs.getString("account"), rs.getString("role"),
                    rs.getInt("status") == 1, rs.getTimestamp("created_at").toInstant(), rs.getString("dao_name"),
                    realm == null ? null : snapshot.require("realms", realm).path("name").asText());
        }, term, term, term, term, size, (page - 1L) * size);
        return new UserPage(rows, total, page, size);
    }

    public JsonNode items() {
        return data.readView().collection("items");
    }

    public ChatMessage publishAd(long actor, String supplied) {
        if (supplied == null || supplied.isBlank() || supplied.codePointCount(0, supplied.length()) > 200
                || supplied.codePoints().anyMatch(c -> Character.isISOControl(c)
                    || Character.getType(c) == Character.SURROGATE || c == 0x2028 || c == 0x2029)) {
            throw new BusinessException(400, "广告须为 1 至 200 字的单行文本");
        }
        String content = supplied.strip();
        moderation.check(actor, null, ModerationScene.ADMIN_AD, content);
        ChatMessage sent = messages.announce("【广告】" + content);
        log.info("广告发布：actorUserId={} messageId={}", actor, sent.id());
        return sent;
    }
}
