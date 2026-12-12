package com.wangchen.market;

import com.wangchen.common.TimeProvider;
import java.sql.Timestamp;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class MarketExpiryJob {
    private static final Logger log = LoggerFactory.getLogger(MarketExpiryJob.class);
    private final JdbcTemplate jdbc;
    private final MarketService market;
    private final TimeProvider time;

    public MarketExpiryJob(JdbcTemplate jdbc, MarketService market, TimeProvider time) {
        this.jdbc = jdbc;
        this.market = market;
        this.time = time;
    }

    @Scheduled(fixedDelay = 300_000)
    public void expireDue() {
        Timestamp cutoff = Timestamp.from(time.now());
        long cursor = 0;
        while (true) {
            var ids = jdbc.queryForList("""
                    SELECT id FROM market_listings WHERE status = 'ACTIVE' AND expires_at <= ? AND id > ?
                    ORDER BY id LIMIT 100
                    """, Long.class, cutoff, cursor);
            for (long id : ids) {
                try {
                    market.expire(id);
                } catch (RuntimeException e) {
                    log.warn("坊市退件未完成，下次重试 listingId={}", id, e);
                }
            }
            if (ids.size() < 100) return;
            cursor = ids.getLast();
        }
    }
}
