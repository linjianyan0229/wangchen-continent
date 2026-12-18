package com.wangchen.player;

import com.wangchen.sect.SectSupport;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;

/** Settle whole recovery ticks only. Called inside the player's gameplay transaction. */
public final class Vitals {
    private Vitals() {}
    private record Row(int hp, int maxHp, int mp, int maxMp, Instant since) {}

    public static boolean settle(JdbcTemplate jdbc, long id, Instant now) {
        var rows = jdbc.query("""
                SELECT hp,max_hp,mp,max_mp,vitals_updated_at FROM players WHERE id=?
                AND flags->>'activeTribulationId' IS NULL AND flags->>'activeRaidId' IS NULL
                AND NOT (flags @> '{"inBattle":true}'::jsonb)
                AND COALESCE(NULLIF(flags->>'activeBattleId',''),NULLIF(flags->>'currentBattleId',''),
                    NULLIF(flags->>'battleId','')) IS NULL
                FOR NO KEY UPDATE
                """, (rs, i) -> new Row(rs.getInt(1),rs.getInt(2),rs.getInt(3),rs.getInt(4),
                        rs.getTimestamp(5).toInstant()), id);
        if (rows.isEmpty()) return false;
        Row r = rows.getFirst();
        if (!now.isAfter(r.since())) return false;
        long elapsed = Duration.between(r.since(), now).toMillis();
        if (elapsed < 20000) return false;
        int level = SectSupport.vein(jdbc, id);
        int speed = 100 + (level == 0 ? 0 : SectSupport.level(level).recoveryPercent());
        long ticks = elapsed * speed / 3_000_000L;
        if (ticks == 0) return false;
        long hp = Math.min(r.maxHp(), r.hp() + ticks * Math.max(4, r.maxHp() * 3L / 100));
        long mp = Math.min(r.maxMp(), r.mp() + ticks * Math.max(3, r.maxMp() * 4L / 100));
        Instant cursor = r.since().plusMillis((ticks * 3_000_000L + speed - 1) / speed);
        boolean changed = hp != r.hp() || mp != r.mp();
        jdbc.update("UPDATE players SET hp=?,mp=?,vitals_updated_at=?,version=version+? WHERE id=?",
                hp, mp, Timestamp.from(cursor), changed ? 1 : 0, id);
        return changed;
    }
}
