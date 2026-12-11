package com.wangchen.ranking;

import cn.dev33.satoken.stp.StpUtil;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RankingService {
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
        long userId = StpUtil.getLoginIdAsLong();
        if (limit < 1 || limit > 100) throw new BusinessException(400, "榜单人数须为 1 至 100");
        List<Integer> statuses = jdbc.queryForList("SELECT status FROM users WHERE id = ?", Integer.class, userId);
        if (statuses.isEmpty()) throw new BusinessException(401, "账号不存在，请重新登录");
        if (statuses.getFirst() != 1) throw new BusinessException(403, "账号已停用");
        List<Long> ids = jdbc.queryForList("SELECT id FROM players WHERE user_id = ?", Long.class, userId);
        if (ids.isEmpty()) throw new BusinessException(404, "尚未创建角色");
        long playerId = ids.getFirst();
        // Rank the entire population before filtering, so myRank remains exact outside Top N.
        List<RankedPlayer> rows = jdbc.query("""
                WITH ranked AS (
                    SELECT id, dao_name, avatar_code, realm_code, realm_order, exp, sect_name, sect_title,
                           ROW_NUMBER() OVER (ORDER BY realm_order DESC, exp DESC, id ASC) AS rank,
                           COUNT(*) OVER () AS total_players
                    FROM players
                )
                SELECT * FROM ranked WHERE rank <= ? OR id = ? ORDER BY rank
                """, (rs, row) -> {
            String realmCode = rs.getString("realm_code");
            RankingEntry entry = new RankingEntry(rs.getLong("rank"), rs.getLong("id"),
                    rs.getString("dao_name"), rs.getString("avatar_code"), realmCode,
                    gameData.require("realms", realmCode).path("name").asText(),
                    rs.getInt("realm_order"), rs.getLong("exp"),
                    rs.getString("sect_name"), rs.getString("sect_title"));
            return new RankedPlayer(entry, rs.getLong("total_players"));
        }, limit, playerId);
        RankingEntry mine = rows.stream().map(RankedPlayer::entry)
                .filter(entry -> entry.playerId() == playerId).findFirst()
                .orElseThrow(() -> new BusinessException(404, "尚未创建角色"));
        return new RankingResponse(time.now(), rows.getFirst().totalPlayers(), mine,
                rows.stream().map(RankedPlayer::entry).filter(entry -> entry.rank() <= limit).toList());
    }

    private record RankedPlayer(RankingEntry entry, long totalPlayers) { }
}
