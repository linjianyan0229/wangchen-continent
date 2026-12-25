package com.wangchen.sect;

import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.player.PlayerAccess;
import com.wangchen.player.PlayerEntity;
import java.sql.Timestamp;
import java.time.ZoneId;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SectSermonService {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private final JdbcTemplate jdbc;
    private final PlayerAccess access;
    private final GameDataRegistry data;
    private final TimeProvider time;

    private final SectSupport support;

    public SectSermonService(JdbcTemplate jdbc, PlayerAccess access, GameDataRegistry data, TimeProvider time, SectSupport support) {
        this.support = support;
        this.jdbc = jdbc; this.access = access; this.data = data; this.time = time;
    }

    public record SermonStatus(int veinLevel, int participantsToday, boolean claimedToday) {}
    public record SermonResult(long expGained, int contributionGained, int veinLevel, int participantsToday, String message) {}
    private record Membership(long sectId, int veinLevel) {}

    @Transactional(readOnly = true)
    public SermonStatus status() {
        long playerId = access.currentId();
        Membership membership = membership(playerId, false);
        var day = time.now().atZone(ZONE).toLocalDate();
        Integer participants = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sect_daily_sermons WHERE sect_id=? AND sermon_date=?",
                Integer.class, membership.sectId(), day);
        Integer claimed = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sect_daily_sermons WHERE player_id=? AND sermon_date=?",
                Integer.class, playerId, day);
        return new SermonStatus(membership.veinLevel(), participants == null ? 0 : participants, claimed != null && claimed > 0);
    }

    @Transactional
    public SermonResult sermon() {
        PlayerEntity player = access.lockCurrent();
        access.requireNoBattle(player);
        Membership membership = membership(player.getId(), true);
        var now = time.now();
        var day = now.atZone(ZONE).toLocalDate();
        var realm = data.require("realms", player.getRealmCode());
        long exp = Math.max(120, Math.round(realm.path("expRequired").asDouble() * (.04 + .008 * membership.veinLevel())));
        int contribution = 20 + membership.veinLevel() * 5;
        int inserted = jdbc.update("INSERT INTO sect_daily_sermons(player_id,sect_id,sermon_date,exp_gained,contribution_gained,created_at) VALUES(?,?,?,?,?,?) ON CONFLICT(player_id,sermon_date) DO NOTHING",
                player.getId(), membership.sectId(), day, exp, contribution, Timestamp.from(now));
        if (inserted == 0) throw new BusinessException(409, "今日已聆听过宗门讲道");
        jdbc.update("UPDATE players SET exp=exp+?,version=version+1 WHERE id=?", exp, player.getId());
        jdbc.update("UPDATE sect_members SET contribution=contribution+?,lifetime_contribution=lifetime_contribution+? WHERE player_id=? AND sect_id=?",
                contribution, contribution, player.getId(), membership.sectId());
        Integer participants = jdbc.queryForObject("SELECT COUNT(*) FROM sect_daily_sermons WHERE sect_id=? AND sermon_date=?",
                Integer.class, membership.sectId(), day);
        int count = participants == null ? 0 : participants;
        support.changed(membership.sectId(), "SERMON");
        return new SermonResult(exp, contribution, membership.veinLevel(), count, "今日已有" + count + "位同门共参大道。");
    }

    private Membership membership(long playerId, boolean lock) {
        String sql = "SELECT s.id,s.spirit_vein_level FROM sect_members m JOIN sects s ON s.id=m.sect_id WHERE m.player_id=?"
                + (lock ? " FOR UPDATE OF m,s" : "");
        List<Membership> rows = jdbc.query(sql, (rs, row) -> new Membership(rs.getLong("id"), rs.getInt("spirit_vein_level")), playerId);
        if (rows.isEmpty()) throw new BusinessException(403, "加入宗门后方可聆听讲道");
        return rows.getFirst();
    }
}
