package com.wangchen.player;

import cn.dev33.satoken.stp.StpUtil;
import com.wangchen.common.BusinessException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** All gameplay writers acquire the player row before reading balances or inventory. */
@Component
public class PlayerAccess {
    private final JdbcTemplate jdbc;

    public PlayerAccess(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    /** Resolve identity without taking a premature leader lock before a multi-player transaction. */
    public long currentId() {
        var ids = jdbc.queryForList("SELECT p.id FROM players p JOIN users u ON u.id=p.user_id WHERE u.id=? AND u.status=1",
                Long.class, StpUtil.getLoginIdAsLong());
        if (ids.isEmpty()) throw new BusinessException(403, "角色不存在或账号已停用");
        return ids.getFirst();
    }

    public PlayerEntity lockCurrent() {
        long userId = StpUtil.getLoginIdAsLong();
        List<Integer> statuses = jdbc.queryForList("SELECT status FROM users WHERE id = ?", Integer.class, userId);
        if (statuses.isEmpty()) throw new BusinessException(401, "账号不存在，请重新登录");
        if (statuses.getFirst() != 1) throw new BusinessException(403, "账号已停用");
        List<PlayerEntity> rows = jdbc.query("SELECT * FROM players WHERE user_id = ? FOR UPDATE",
                (rs, row) -> read(rs), userId);
        if (rows.isEmpty()) throw new BusinessException(404, "尚未创建角色");
        return rows.getFirst();
    }

    /** Server-side writers (including battle settlement) serialize mutations without blocking
     * KEY SHARE from a concurrent listing's proceeds mail. A deleting battle must acquire
     * its listing locks before DELETE escalates to an exclusive player lock. */
    public PlayerEntity lockPlayer(long playerId) {
        List<PlayerEntity> rows = jdbc.query("SELECT * FROM players WHERE id = ? FOR NO KEY UPDATE",
                (rs, row) -> read(rs), playerId);
        if (rows.isEmpty()) throw new BusinessException(404, "角色不存在");
        return rows.getFirst();
    }

    public void requireNoBattle(PlayerEntity player) {
        if (inBattle(player)) throw new BusinessException(409, "正在激战中，请先结束当前战斗");
        if (inTribulation(player)) throw new BusinessException(409, "正在渡雷劫，暂不可进行其他战斗或修行操作");
    }

    public boolean canStartBreakthrough(PlayerEntity player) {
        return !inBattle(player) && !inTribulation(player);
    }

    private static boolean inBattle(PlayerEntity player) {
        var flags = player.getFlags();
        return flags != null && (Boolean.TRUE.equals(flags.get("inBattle"))
                || nonempty(flags.get("battleId")) || nonempty(flags.get("currentBattleId"))
                || nonempty(flags.get("activeRaidId")) || nonempty(flags.get("activeBattleId")));
    }

    private static boolean inTribulation(PlayerEntity player) {
        var flags = player.getFlags();
        return flags != null && (nonempty(flags.get("activeTribulationId")) || nonempty(flags.get("activeTribulation")));
    }

    private static boolean nonempty(Object value) {
        return value != null && !value.toString().isBlank();
    }

    private static PlayerEntity read(ResultSet rs) throws SQLException {
        PlayerEntity p = new PlayerEntity();
        p.setId(rs.getLong("id")); p.setUserId(rs.getLong("user_id"));
        p.setDaoName(rs.getString("dao_name")); p.setAvatarCode(rs.getString("avatar_code"));
        p.setSectName(rs.getString("sect_name")); p.setSectTitle(rs.getString("sect_title"));
        p.setAlchemyRank(rs.getString("alchemy_rank"));
        p.setVitalsUpdatedAt(rs.getTimestamp("vitals_updated_at").toInstant());
        var mute = rs.getTimestamp("muted_until");
        if (mute != null) p.setMutedUntil(mute.toInstant());
        p.setSpiritRoot(rs.getString("spirit_root")); p.setRealmCode(rs.getString("realm_code"));
        p.setRealmOrder(rs.getInt("realm_order")); p.setExp(rs.getLong("exp"));
        p.setSpiritStones(rs.getLong("spirit_stones"));
        p.setHp(rs.getInt("hp")); p.setMaxHp(rs.getInt("max_hp"));
        p.setMp(rs.getInt("mp")); p.setMaxMp(rs.getInt("max_mp"));
        p.setAtk(rs.getInt("atk")); p.setDef(rs.getInt("def")); p.setSpd(rs.getInt("spd"));
        p.setStamina(rs.getInt("stamina")); p.setMaxStamina(rs.getInt("max_stamina"));
        p.setStaminaUpdatedAt(rs.getTimestamp("stamina_updated_at").toInstant());
        p.setIdleRegionCode(rs.getString("idle_region_code"));
        p.setIdleSettledAt(rs.getTimestamp("idle_settled_at").toInstant());
        p.setIdleExpRemainder(rs.getBigDecimal("idle_exp_remainder"));
        p.setIdleStonesRemainder(rs.getBigDecimal("idle_stones_remainder"));
        var start = rs.getTimestamp("exp_buff_started_at");
        var until = rs.getTimestamp("exp_buff_until");
        p.setExpBuffStartedAt(start == null ? null : start.toInstant());
        p.setExpBuffUntil(until == null ? null : until.toInstant());
        p.setExpBuffRatio(rs.getBigDecimal("exp_buff_ratio"));
        p.setFlags(PlayerJsonTypeHandler.readObject(rs.getString("flags")));
        p.setVersion(rs.getInt("version"));
        p.setLastOnlineAt(rs.getTimestamp("last_online_at").toInstant());
        p.setCreatedAt(rs.getTimestamp("created_at").toInstant());
        return p;
    }
}
