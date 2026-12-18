package com.wangchen.raid;

import com.wangchen.common.TimeProvider;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class RaidExpiryJob {
    private final SecretRaidManager raids;
    private final JdbcTemplate db;
    private final TimeProvider time;

    public RaidExpiryJob(SecretRaidManager raids, JdbcTemplate db, TimeProvider time) {
        this.raids = raids;
        this.db = db;
        this.time = time;
    }

    @Scheduled(fixedRate = 1000)
    public void tick() {
        var expired =
                db.queryForList(
                        "SELECT id FROM secret_teams WHERE status='IN_RAID' AND"
                            + " (raid_state->>'roundDeadlineAt')::bigint<=?",
                        Long.class,
                        time.now().toEpochMilli());
        for (long id : expired)
            try {
                raids.expire(id);
            } catch (RuntimeException e) {
                org.slf4j.LoggerFactory.getLogger(getClass()).error("远征结算失败，将重试 team={}", id, e);
            }
    }
}
