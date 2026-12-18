package com.wangchen.raid;

import com.wangchen.common.ApiResponse;
import com.wangchen.player.PlayerAccess;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/raid")
public class SecretRaidController {
    private final SecretRaidManager raids;
    private final PlayerAccess access;
    private final JdbcTemplate db;

    public SecretRaidController(SecretRaidManager raids, PlayerAccess access, JdbcTemplate db) {
        this.raids = raids;
        this.access = access;
        this.db = db;
    }

    public record RaidLog(
            String raidId,
            String regionCode,
            String bossName,
            String teamTitle,
            int teamSize,
            int rounds,
            String mvpDaoName,
            String finishedAt) {}

    @GetMapping("/current")
    public ApiResponse<SecretRaidSession.Snapshot> current() {
        return ApiResponse.ok(raids.current(access.currentId()));
    }

    @GetMapping("/logs")
    public ApiResponse<List<RaidLog>> logs(
            @RequestParam(defaultValue = "") String regionCode,
            @RequestParam(defaultValue = "10") int limit) {
        access.currentId();
        return ApiResponse.ok(
                db.query(
                        """
SELECT raid_id,region_code,boss_name,summary_json->>'teamTitle',team_size,rounds,mvp_dao_name,finished_at
FROM secret_raid_logs WHERE outcome='VICTORY' AND (?='' OR region_code=?) ORDER BY finished_at DESC,id DESC LIMIT ?
""",
                        (r, k) ->
                                new RaidLog(
                                        r.getString(1),
                                        r.getString(2),
                                        r.getString(3),
                                        r.getString(4),
                                        r.getInt(5),
                                        r.getInt(6),
                                        r.getString(7),
                                        r.getTimestamp(8).toInstant().toString()),
                        regionCode,
                        regionCode,
                        Math.clamp(limit, 1, 50)));
    }
}
