package com.wangchen.sect;

import cn.dev33.satoken.stp.StpUtil;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Read one consistent roster and only expose applications to the current reviewers. */
@Service
public class SectQueries {
    static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private static final int PAGE_SIZE = 20;
    private static final String SUMMARY = """
            SELECT s.*, leader.dao_name AS leader_name,
                (SELECT count(*) FROM sect_members m WHERE m.sect_id = s.id) AS member_count
            FROM sects s JOIN players leader ON leader.id = s.leader_id
            """;
    public record SectSummary(long id, String name, long leaderId, String leaderName, int level, int spiritVeinLevel,
                          int memberCount, int memberCap, String joinMode, int expPercent, int recoveryPercent,
                          Integer nextUpgradeCost) {}
    public record SectPage(List<SectSummary> sects, int page, int pageSize, long total) {}
    public record SectMember(long playerId, String daoName, String avatarCode, String realmCode, int realmOrder,
                         String role, String customTitle, String alchemyRank, long contribution, long lifetimeContribution, Instant joinedAt) {}
    public record SectApplication(long id, long playerId, String daoName, String realmCode, int realmOrder,
                              String message, Instant createdAt) {}
    public record SectMe(long playerId, long spiritStones, long exp, SectSummary sect, String role, long contribution, long lifetimeContribution,
                     LocalDate lastCheckinDate, boolean checkedInToday, long funds, String notice,
                     List<SectMember> members, List<SectApplication> applications, List<Long> pendingSectIds) {}

    private final JdbcTemplate jdbc;
    private final TimeProvider time;

    public SectQueries(JdbcTemplate jdbc, TimeProvider time) {
        this.jdbc = jdbc;
        this.time = time;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SectPage list(int page) {
        if (page < 1) throw new BusinessException(400, "页码须为正数");
        long total = jdbc.queryForObject("SELECT count(*) FROM sects", Long.class);
        var rows = jdbc.query(SUMMARY + " ORDER BY s.created_at DESC, s.id DESC LIMIT ? OFFSET ?",
                (rs, row) -> summary(rs), PAGE_SIZE, (page - 1L) * PAGE_SIZE);
        return new SectPage(rows, page, PAGE_SIZE, total);
    }

    private static SectSummary summary(ResultSet rs) throws SQLException {
        int vein = rs.getInt("spirit_vein_level");
        var bonus = SectSupport.level(vein);
        return new SectSummary(rs.getLong("id"), rs.getString("name"), rs.getLong("leader_id"),
                rs.getString("leader_name"), rs.getInt("level"), vein, rs.getInt("member_count"),
                rs.getInt("member_cap"), rs.getString("join_mode"), bonus.expPercent(), bonus.recoveryPercent(),
                vein == 5 ? null : SectSupport.level(vein + 1).cost());
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SectMe me() {
        var ids = jdbc.queryForList("""
                SELECT p.id FROM players p JOIN users u ON u.id = p.user_id WHERE u.id = ? AND u.status = 1
                """, Long.class, StpUtil.getLoginIdAsLong());
        if (ids.isEmpty()) throw new BusinessException(404, "当前角色不存在或已停用");
        return mine(ids.getFirst());
    }

    /** Also used inside the writer's existing transaction, after sync(). */
    SectMe mine(long playerId) {
        var self = jdbc.queryForObject("""
                SELECT p.spirit_stones, p.exp, m.sect_id, m.role, m.contribution, m.lifetime_contribution, m.last_checkin_date
                FROM players p LEFT JOIN sect_members m ON m.player_id = p.id WHERE p.id = ?
                """, (rs, row) -> new Self(rs.getLong("spirit_stones"), rs.getLong("exp"),
                rs.getObject("sect_id", Long.class), rs.getString("role"), rs.getLong("contribution"), rs.getLong("lifetime_contribution"),
                rs.getObject("last_checkin_date", LocalDate.class)), playerId);
        if (self.sectId() == null) {
            var pending = jdbc.queryForList("""
                    SELECT sect_id FROM sect_applications WHERE player_id = ? AND status = 'PENDING' ORDER BY id
                    """, Long.class, playerId);
            return new SectMe(playerId, self.stones(), self.exp(), null, null, 0, 0, null, false, 0, null,
                    List.of(), List.of(), pending);
        }
        long sectId = self.sectId();
        var detail = jdbc.queryForObject(SUMMARY + " WHERE s.id = ?",
                (rs, row) -> new Detail(summary(rs), rs.getLong("funds"), rs.getString("notice")), sectId);
        var members = jdbc.query("""
                SELECT p.id, p.dao_name, p.avatar_code, p.realm_code, p.realm_order, p.alchemy_rank,
                       m.role, m.custom_title, m.contribution, m.lifetime_contribution, m.joined_at
                FROM sect_members m JOIN players p ON p.id = m.player_id WHERE m.sect_id = ?
                ORDER BY CASE m.role WHEN 'LEADER' THEN 0 WHEN 'ELDER' THEN 1 ELSE 2 END,
                         m.lifetime_contribution DESC, m.joined_at, m.id
                """, (rs, row) -> new SectMember(rs.getLong("id"), rs.getString("dao_name"), rs.getString("avatar_code"),
                rs.getString("realm_code"), rs.getInt("realm_order"), rs.getString("role"), rs.getString("custom_title"),
                rs.getString("alchemy_rank"), rs.getLong("contribution"), rs.getLong("lifetime_contribution"), rs.getTimestamp("joined_at").toInstant()), sectId);
        List<SectApplication> applications = "DISCIPLE".equals(self.role()) ? List.of() : jdbc.query("""
                SELECT a.id, a.player_id, p.dao_name, p.realm_code, p.realm_order, a.message, a.created_at
                FROM sect_applications a JOIN players p ON p.id = a.player_id
                WHERE a.sect_id = ? AND a.status = 'PENDING' ORDER BY a.created_at, a.id
                """, (rs, row) -> new SectApplication(rs.getLong("id"), rs.getLong("player_id"), rs.getString("dao_name"),
                rs.getString("realm_code"), rs.getInt("realm_order"), rs.getString("message"),
                rs.getTimestamp("created_at").toInstant()), sectId);
        return new SectMe(playerId, self.stones(), self.exp(), detail.sect(), self.role(), self.contribution(), self.lifetimeContribution(),
                self.lastDate(), time.now().atZone(SHANGHAI).toLocalDate().equals(self.lastDate()),
                detail.funds(), detail.notice(), members, applications, List.of());
    }

    private record Self(long stones, long exp, Long sectId, String role, long contribution, long lifetimeContribution, LocalDate lastDate) {}
    private record Detail(SectSummary sect, long funds, String notice) {}
}
