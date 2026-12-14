package com.wangchen.tribulation;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.slf4j.LoggerFactory;

@Component
public class TribulationExpiryJob {
    private final JdbcTemplate jdbc;
    private final TribulationService service;
    public TribulationExpiryJob(JdbcTemplate jdbc, TribulationService service) { this.jdbc = jdbc; this.service = service; }
    @Scheduled(fixedDelay = 15_000)
    public void expireDue() {
        for (long id : jdbc.queryForList("SELECT id FROM players WHERE flags->>'activeTribulationId' IS NOT NULL ORDER BY id", Long.class)) {
            try { service.expire(id); }
            catch (RuntimeException e) { LoggerFactory.getLogger(getClass()).warn("天劫超时结算将重试 playerId={}", id, e); }
        }
    }
}
