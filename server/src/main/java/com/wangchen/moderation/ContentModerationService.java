package com.wangchen.moderation;

import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class ContentModerationService {
    private static final String REJECTED = "发言或文本包含违规内容（严禁色情、暴露、暴力、灰产、广告、链接、政治等题材），已被山门禁制拦截。";
    private final JdbcTemplate jdbc;
    private final TimeProvider time;
    private final ModerationAudit audit;
    private final String extraPath;
    private volatile ModerationRules rules;

    @Autowired
    ContentModerationService(JdbcTemplate jdbc, TimeProvider time, ModerationAudit audit,
                             @Value("${MODERATION_EXTRA_RULES_PATH:}") String extraPath) {
        this.jdbc = jdbc;
        this.time = time;
        this.audit = audit;
        this.extraPath = extraPath;
        rules = ModerationRules.load(extraPath);
    }

    /** Standalone construction for callers outside the Spring container. */
    public ContentModerationService(JdbcTemplate jdbc, TimeProvider time) {
        this(jdbc, time, new ModerationAudit(jdbc), System.getenv().getOrDefault("MODERATION_EXTRA_RULES_PATH", ""));
    }

    /** Validate both candidates before publishing. The game registry already stages its own reload. */
    public synchronized String reloadWith(Supplier<String> reloadGameData) {
        ModerationRules candidate = ModerationRules.load(extraPath);
        String version = reloadGameData.get();
        rules = candidate;
        return version;
    }

    /** Pass the authenticated author, never a recipient. Check chat after locking its sender. */
    public void check(long userId, Long playerId, ModerationScene scene, String text) {
        if (scene == ModerationScene.TEAM_CHAT || scene == ModerationScene.WORLD_CHAT || scene == ModerationScene.SECT_CHAT) {
            if (playerId == null) throw new IllegalArgumentException("聊天须指定角色");
            Timestamp until = jdbc.queryForObject("SELECT muted_until FROM players WHERE id = ? AND user_id = ?",
                    Timestamp.class, playerId, userId);
            if (until != null) {
                Instant now = time.now();
                if (until.toInstant().isAfter(now)) {
                    long seconds = Duration.between(now, until.toInstant()).plusNanos(999_999_999).toSeconds();
                    throw new BusinessException(40320, "已被山门禁言，剩余 " + seconds + " 秒后解禁。");
                }
            }
        }
        ModerationRules.Match hit = rules.match(text);
        if (hit == null) return;
        audit.record(userId, playerId, scene, hit, text, time.now());
        if (scene == ModerationScene.ADMIN_AD) {
            throw new BusinessException(40020, "广告未通过审核，请移除联系方式、外链或其他违规内容。");
        }
        throw new BusinessException(40020, REJECTED);
    }
}
