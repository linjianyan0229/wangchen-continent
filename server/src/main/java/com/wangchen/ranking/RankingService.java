package com.wangchen.ranking;

import cn.dev33.satoken.stp.StpUtil;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RankingService {
    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");
    private final JdbcTemplate jdbc;
    private final GameDataRegistry gameData;
    private final TimeProvider time;

    public RankingService(JdbcTemplate jdbc, GameDataRegistry gameData, TimeProvider time) {
        this.jdbc = jdbc;
        this.gameData = gameData;
        this.time = time;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public RankingResponse ranking(int limit) {
        return ranking("REALM", limit);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public RankingResponse ranking(String suppliedType, int limit) {
        long userId = StpUtil.getLoginIdAsLong();
        if (limit < 1 || limit > 100) throw new BusinessException(400, "榜单人数须为 1 至 100");
        String type = suppliedType == null ? "REALM" : suppliedType.toUpperCase(java.util.Locale.ROOT);
        String from, ordering, metric, label, extraColumns;
        switch (type) {
            case "REALM" -> { from = "players p"; ordering = "realm_order DESC,exp DESC,id ASC"; metric = "p.exp"; extraColumns = "NULL::timestamptz AS best_reached_at"; label = "修为"; }
            case "POWER" -> { from = "players p"; ordering = "metric_value DESC,id ASC"; metric = "ROUND(p.max_hp*0.18+p.max_mp*0.08+p.atk*3.8+p.def*3.0+p.spd*4.5)::bigint"; extraColumns = "NULL::timestamptz AS best_reached_at"; label = "综合战力"; }
            case "TOWER" -> { from = "players p LEFT JOIN tower_progress tp ON tp.player_id=p.id";
                ordering = "metric_value DESC,best_reached_at ASC NULLS LAST,id ASC"; metric = "COALESCE(tp.best_floor,0)"; extraColumns = "tp.best_reached_at"; label = "最高层"; }
            case "CONTRIBUTION" -> { from = "players p LEFT JOIN sect_members sm ON sm.player_id=p.id";
                ordering = "metric_value DESC,id ASC"; metric = "COALESCE(sm.lifetime_contribution,0)"; extraColumns = "NULL::timestamptz AS best_reached_at"; label = "累计贡献"; }
            default -> throw new BusinessException(400, "未知天骄榜类型");
        }
        long playerId = currentPlayerId(userId, false);
        // Rank the entire population before filtering, so myRank remains exact outside Top N.
        String sql = "WITH source AS (SELECT p.id,p.dao_name,p.avatar_code,p.realm_code,p.realm_order,p.exp,p.sect_name,p.sect_title,"
                + metric + " AS metric_value," + extraColumns + " FROM " + from + "), ranked AS ("
                + "SELECT source.*,ROW_NUMBER() OVER (ORDER BY " + ordering + ") AS rank,COUNT(*) OVER () AS total_players FROM source) "
                + "SELECT * FROM ranked WHERE rank<=? OR id=? ORDER BY rank";
        List<RankedPlayer> rows = jdbc.query(sql, (rs, row) -> {
            String realmCode = rs.getString("realm_code");
            RankingEntry entry = new RankingEntry(rs.getLong("rank"), rs.getLong("id"),
                    rs.getString("dao_name"), rs.getString("avatar_code"), realmCode,
                    gameData.require("realms", realmCode).path("name").asText(),
                    rs.getInt("realm_order"), rs.getLong("exp"),
                    rs.getString("sect_name"), rs.getString("sect_title"),rs.getLong("metric_value"),label);
            return new RankedPlayer(entry, rs.getLong("total_players"));
        }, limit, playerId);
        RankingEntry mine = rows.stream().map(RankedPlayer::entry)
                .filter(entry -> entry.playerId() == playerId).findFirst()
                .orElseThrow(() -> new BusinessException(404, "尚未创建角色"));
        return new RankingResponse(time.now(), type, rows.getFirst().totalPlayers(), mine,
                rows.stream().map(RankedPlayer::entry).filter(entry -> entry.rank() <= limit).toList());
    }

    private long currentPlayerId(long userId, boolean lock) {
        List<Integer> statuses = jdbc.queryForList("SELECT status FROM users WHERE id = ?", Integer.class, userId);
        if (statuses.isEmpty()) throw new BusinessException(401, "账号不存在，请重新登录");
        if (statuses.getFirst() != 1) throw new BusinessException(403, "账号已停用");
        List<Long> ids = jdbc.queryForList("SELECT id FROM players WHERE user_id = ?" + (lock ? " FOR KEY SHARE" : ""), Long.class, userId);
        if (ids.isEmpty()) throw new BusinessException(404, "尚未创建角色");
        return ids.getFirst();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public FallenRanking fallen(String sort, int page, int pageSize) {
        if (page < 1 || pageSize < 1 || pageSize > 50) throw new BusinessException(400, "页码须为正数，每页限 1 至 50 位");
        String ordering = switch (sort) {
            case "LATEST" -> "f.died_at DESC, f.id DESC";
            case "REALM" -> "f.realm_order DESC, f.exp DESC, f.id ASC";
            default -> throw new BusinessException(400, "未知英灵碑排序方式");
        };
        long playerId = currentPlayerId(StpUtil.getLoginIdAsLong(), false);
        Instant now = time.now();
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM fallen_cultivators", Long.class);
        var entries = jdbc.query("""
                SELECT f.*, t.fallen_id IS NOT NULL AS tributed_today
                FROM fallen_cultivators f LEFT JOIN fallen_tributes t
                  ON t.fallen_id=f.id AND t.player_id=? AND t.tribute_date=?
                ORDER BY %s LIMIT ? OFFSET ?
                """.formatted(ordering), (rs, row) -> new FallenEntry(rs.getLong("id"), rs.getString("dao_name"),
                rs.getString("avatar_code"), rs.getString("spirit_root"), rs.getString("sect_name"), rs.getString("sect_title"),
                rs.getString("realm_code"), rs.getString("realm_name"), rs.getInt("realm_order"), rs.getLong("exp"),
                rs.getString("cause_type"), rs.getString("cause_name"), rs.getString("region_name"), rs.getInt("tribute_count"),
                rs.getBoolean("tributed_today"), rs.getTimestamp("died_at").toInstant()),
                playerId, now.atZone(BEIJING).toLocalDate(), pageSize, (page - 1L) * pageSize);
        return new FallenRanking(now, total, page, pageSize, entries);
    }

    @Transactional
    public TributeResult tribute(long fallenId) {
        long playerId = currentPlayerId(StpUtil.getLoginIdAsLong(), true);
        var names = jdbc.queryForList("SELECT dao_name FROM fallen_cultivators WHERE id=? FOR KEY SHARE", String.class, fallenId);
        if (names.isEmpty()) throw new BusinessException(404, "未找到此位先烈的碑文");
        var today = time.now().atZone(BEIJING).toLocalDate();
        int inserted = jdbc.update("""
                INSERT INTO fallen_tributes(fallen_id, player_id, tribute_date) VALUES (?, ?, ?)
                ON CONFLICT (fallen_id, player_id, tribute_date) DO NOTHING
                """, fallenId, playerId, today);
        if (inserted == 0) throw new BusinessException(409, "今日已为此位先烈敬香");
        int count = jdbc.queryForObject("""
                UPDATE fallen_cultivators SET tribute_count=tribute_count+1 WHERE id=? RETURNING tribute_count
                """, Integer.class, fallenId);
        return new TributeResult(fallenId, count, true, "清香一柱，愿【" + names.getFirst() + "】道友早登仙途。");
    }

    public record FallenRanking(Instant updatedAt, long totalFallen, int page, int pageSize, List<FallenEntry> entries) {}
    public record FallenEntry(long id, String daoName, String avatarCode, String spiritRoot, String sectName,
                              String sectTitle, String realmCode, String realmName, int realmOrder, long exp,
                              String causeType, String causeName, String regionName, int tributeCount,
                              boolean tributedToday, Instant diedAt) {}
    public record TributeResult(long fallenId, int tributeCount, boolean tributedToday, String message) {}

    private record RankedPlayer(RankingEntry entry, long totalPlayers) { }
}
