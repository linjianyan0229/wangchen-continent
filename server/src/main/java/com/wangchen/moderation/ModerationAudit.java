package com.wangchen.moderation;

import com.zaxxer.hikari.HikariDataSource;
import jakarta.annotation.PreDestroy;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@Component
final class ModerationAudit {
    private static final Duration WINDOW = Duration.ofMinutes(10);
    private static final int LIMIT = 5;
    private final HikariDataSource pool;
    private final JdbcTemplate jdbc;

    // afterCompletion runs after PostgreSQL releases row locks but before Spring returns
    // the outer connection. Never make all busy application connections wait for one more.
    @Autowired
    ModerationAudit(DataSourceProperties properties, @Value("${spring.datasource.hikari.schema:}") String schema) {
        pool = properties.initializeDataSourceBuilder().type(HikariDataSource.class).build();
        pool.setPoolName("moderation-audit");
        pool.setMinimumIdle(0);
        pool.setMaximumPoolSize(2);
        if (!schema.isBlank()) pool.setSchema(schema);
        jdbc = new JdbcTemplate(pool);
    }

    ModerationAudit(JdbcTemplate jdbc) {
        this.pool = null;
        this.jdbc = jdbc;
    }

    @PreDestroy
    void close() {
        if (pool != null) pool.close();
    }

    void record(long userId, Long playerId, ModerationScene scene, ModerationRules.Match match,
                String text, Instant now) {
        // Defer the entire write until the caller releases its locks. No transaction
        // waiting for an audit connection may still own a player row needed by an auditor.
        Runnable apply = () -> persist(userId, playerId, scene, match, text, now);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCompletion(int status) { apply.run(); }
            });
        } else {
            apply.run();
        }
    }

    private void persist(long userId, Long playerId, ModerationScene scene, ModerationRules.Match match,
                         String text, Instant now) {
        var tx = new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource()));
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.executeWithoutResult(status -> {
            // Serialize counts even across servers. Death may have deleted the actor;
            // retain the audit row regardless, without touching a replacement character.
            if (playerId != null) {
                jdbc.queryForList("SELECT id FROM players WHERE id = ? AND user_id = ? FOR UPDATE",
                        Long.class, playerId, userId);
            }
            jdbc.update("""
                    INSERT INTO moderation_logs (user_id, player_id, scene, category, matched_rule, content_excerpt, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, userId, playerId, scene.name(), match.category().name(), truncate(match.rule(), 120),
                    truncate(text, 200), Timestamp.from(now));
            if (playerId == null) return;
            jdbc.update("""
                    UPDATE players SET muted_until = GREATEST(muted_until, ?)
                    WHERE id = ? AND user_id = ? AND EXISTS (
                        SELECT 1 FROM moderation_logs WHERE player_id = ? AND created_at > ?
                        OFFSET ? LIMIT 1)
                    """, Timestamp.from(now.plus(WINDOW)), playerId, userId, playerId,
                    Timestamp.from(now.minus(WINDOW)), LIMIT - 1);
        });
    }

    private static String truncate(String value, int length) {
        int count = Math.min(length, value.codePointCount(0, value.length()));
        return value.substring(0, value.offsetByCodePoints(0, count)).replace('\0', '\uFFFD');
    }
}
