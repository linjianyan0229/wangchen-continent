package com.wangchen.tribulation;

import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class TribulationLogRepository {
    private final JdbcTemplate jdbc;

    public TribulationLogRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(long playerId, String fromRealm, String toRealm, String outcome,
                       int wavesSurvived, int totalWaves, Instant at) {
        jdbc.update("""
                INSERT INTO tribulation_logs
                    (player_id, from_realm_code, to_realm_code, outcome, waves_survived, total_waves, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, playerId, fromRealm, toRealm, outcome, wavesSurvived, totalWaves, Timestamp.from(at));
    }
}
