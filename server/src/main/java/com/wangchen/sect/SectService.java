package com.wangchen.sect;

import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.mail.MailService;
import com.wangchen.moderation.ContentModerationService;
import com.wangchen.moderation.ModerationScene;
import com.wangchen.player.PlayerAccess;
import com.wangchen.player.PlayerEntity;
import com.wangchen.sect.SectQueries.SectMe;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class SectService {
    private static final int CREATE_COST = 500;
    private final JdbcTemplate jdbc;
    private final PlayerAccess access;
    private final TimeProvider time;
    private final ContentModerationService moderation;
    private final MailService mail;
    private final SectSupport support;
    private final SectQueries queries;

    public SectService(JdbcTemplate jdbc, PlayerAccess access, TimeProvider time, ContentModerationService moderation,
                       MailService mail, SectSupport support, SectQueries queries) {
        this.jdbc = jdbc;
        this.access = access;
        this.time = time;
        this.moderation = moderation;
        this.mail = mail;
        this.support = support;
        this.queries = queries;
    }

    public SectMe create(String name, String joinMode, String notice) {
        var player = access.lockCurrent();
        access.requireNoBattle(player);
        requireUnaffiliated(player.getId());
        if (player.getRealmOrder() < 2) throw new BusinessException(403, "炼气中期方可开山立派");
        if (player.getSpiritStones() < CREATE_COST) throw new BusinessException(409, "建宗需五百灵石");
        String title = text(player, ModerationScene.SECT_NAME, name, 2, 12);
        String announcement = notice == null ? null : text(player, ModerationScene.SECT_NOTICE, notice, 0, 300);
        String mode = joinMode == null ? "APPROVAL" : mode(joinMode);
        Instant now = time.now();
        long sectId;
        try {
            sectId = jdbc.queryForObject("""
                    INSERT INTO sects(name, leader_id, member_cap, join_mode, created_at)
                    VALUES (?, ?, ?, ?, ?) RETURNING id
                    """, Long.class, title, player.getId(), SectSupport.level(1).cap(), mode, Timestamp.from(now));
        } catch (DuplicateKeyException duplicate) {
            throw new BusinessException(409, "宗门名已被使用");
        }
        if (announcement != null) jdbc.update("UPDATE sects SET notice = ? WHERE id = ?", announcement, sectId);
        jdbc.update("UPDATE players SET spirit_stones = spirit_stones - ?, version = version + 1 WHERE id = ?",
                CREATE_COST, player.getId());
        audit(player.getId(), sectId, "SECT_CREATE", -CREATE_COST, 0, now);
        join(sectId, player.getId(), "LEADER", now);
        support.changed(sectId, "CREATED");
        return queries.mine(player.getId());
    }

    public SectMe apply(long sectId, String message) {
        var player = access.lockCurrent();
        requireUnaffiliated(player.getId());
        String note = text(player, ModerationScene.SECT_APP, message == null ? "" : message, 0, 120);
        var rows = jdbc.queryForList("SELECT join_mode FROM sects WHERE id = ? FOR UPDATE", String.class, sectId);
        if (rows.isEmpty()) throw new BusinessException(404, "宗门不存在");
        requireSpace(sectId);
        Instant now = time.now();
        if ("OPEN".equals(rows.getFirst())) {
            join(sectId, player.getId(), "DISCIPLE", now);
            support.changed(sectId, "JOINED");
        } else {
            int created = jdbc.update("""
                    INSERT INTO sect_applications(sect_id, player_id, message, created_at)
                    VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING
                    """, sectId, player.getId(), note, Timestamp.from(now));
            if (created == 0) throw new BusinessException(409, "已提交申请，请等待审批");
            support.changed(sectId, "APPLIED");
        }
        return queries.mine(player.getId());
    }

    public SectMe review(long appId, boolean approve) {
        var actor = access.lockCurrent();
        var sect = lockMine(actor);
        sect.requireManager();
        var rows = jdbc.queryForList("""
                SELECT player_id FROM sect_applications WHERE id = ? AND sect_id = ? AND status = 'PENDING'
                """, Long.class, appId, sect.id());
        if (rows.isEmpty()) throw new BusinessException(409, "申请不存在或已处理");
        long applicant = rows.getFirst();
        lockExtra(applicant);
        Instant now = time.now();
        int changed = jdbc.update("""
                UPDATE sect_applications SET status = ?, handled_by = ?, handled_at = ?
                WHERE id = ? AND sect_id = ? AND status = 'PENDING'
                """, approve ? "APPROVED" : "REJECTED", actor.getId(), Timestamp.from(now), appId, sect.id());
        if (changed != 1) throw new BusinessException(409, "申请已失效");
        if (approve) {
            requireUnaffiliated(applicant);
            requireSpace(sect.id());
            join(sect.id(), applicant, "DISCIPLE", now);
        }
        mail.sendNotice(applicant, "宗门申请结果", "【" + sect.name() + "】" + (approve ? "已通过你的入宗申请。" : "未通过你的入宗申请。"));
        support.changed(sect.id(), approve ? "APPROVED" : "REJECTED");
        return queries.mine(actor.getId());
    }

    public SectMe checkin(String type) {
        var actor = access.lockCurrent();
        var sect = lockMine(actor);
        boolean paid = "STONES".equals(type);
        if (!paid && !"FREE".equals(type)) throw new BusinessException(400, "请选择吐纳或灵石供奉");
        Instant now = time.now();
        LocalDate today = now.atZone(SectQueries.SHANGHAI).toLocalDate();
        int changed = jdbc.update("""
                UPDATE sect_members SET contribution = contribution + ?, lifetime_contribution = lifetime_contribution + ?, last_checkin_date = ?
                WHERE sect_id = ? AND player_id = ? AND (last_checkin_date IS NULL OR last_checkin_date < ?)
                """, paid ? 45 : 10, paid ? 45 : 10, today, sect.id(), actor.getId(), today);
        if (changed != 1) throw new BusinessException(409, "今日已供奉");
        if (paid) {
            if (actor.getSpiritStones() < 50) throw new BusinessException(409, "供奉需五十灵石");
            jdbc.update("""
                    UPDATE players SET spirit_stones = spirit_stones - 50, exp = exp + 50, version = version + 1
                    WHERE id = ?
                    """, actor.getId());
        }
        jdbc.update("UPDATE sects SET funds = funds + ?, version = version + 1 WHERE id = ?", paid ? 60 : 15, sect.id());
        audit(actor.getId(), sect.id(), "SECT_CHECKIN", paid ? -50 : 0, paid ? 50 : 0, now);
        support.changed(sect.id(), "CHECKIN");
        return queries.mine(actor.getId());
    }

    public SectMe upgradeVein() {
        var actor = access.lockCurrent();
        var sect = lockMine(actor);
        sect.requireManager();
        if (sect.vein() >= 5) throw new BusinessException(409, "灵脉已达最高等级");
        var next = SectSupport.level(sect.vein() + 1);
        int changed = jdbc.update("""
                UPDATE sects SET level = ?, spirit_vein_level = ?, member_cap = ?, funds = funds - ?, version = version + 1
                WHERE id = ? AND funds >= ?
                """, next.level(), next.level(), next.cap(), next.cost(), sect.id(), next.cost());
        if (changed != 1) throw new BusinessException(409, "宗门资金不足");
        support.changed(sect.id(), "VEIN_UPGRADED");
        return queries.mine(actor.getId());
    }

    public SectMe role(long playerId, String role) {
        var actor = access.lockCurrent();
        var sect = lockMine(actor);
        sect.requireLeader();
        String previous = targetRole(sect.id(), actor.getId(), playerId);
        if (previous.equals(role)) throw new BusinessException(409, "该成员已是此职位");
        String title = title(role);
        if ("ELDER".equals(role) && jdbc.queryForObject("""
                SELECT count(*) FROM sect_members WHERE sect_id = ? AND role = 'ELDER'
                """, Integer.class, sect.id()) >= 2) throw new BusinessException(409, "长老最多两名");
        lockExtra(playerId);
        boolean transfer = "LEADER".equals(role);
        if (transfer) {
            // Swap offices: handing leadership to an elder frees exactly one elder seat.
            setRole(sect.id(), actor.getId(), previous);
            jdbc.update("UPDATE sects SET leader_id = ?, version = version + 1 WHERE id = ?", playerId, sect.id());
        }
        setRole(sect.id(), playerId, role);
        if (transfer) support.sync(actor.getId());
        support.sync(playerId);
        mail.sendNotice(playerId, transfer ? "宗主禅让" : "宗门任免", "你在【" + sect.name() + "】的职位已变更为" + title + "。");
        support.changed(sect.id(), transfer ? "TRANSFERRED" : "ROLE_CHANGED");
        return queries.mine(actor.getId());
    }

    private void setRole(long sectId, long playerId, String role) {
        jdbc.update("UPDATE sect_members SET role = ?, custom_title = ? WHERE sect_id = ? AND player_id = ?",
                role, title(role), sectId, playerId);
    }

    private static String title(String role) {
        if (role == null) throw new BusinessException(400, "请选择职位");
        return switch (role) {
            case "LEADER" -> "宗主";
            case "ELDER" -> "长老";
            case "DISCIPLE" -> "内门弟子";
            default -> throw new BusinessException(400, "无效的宗门职位");
        };
    }

    private String targetRole(long sectId, long actor, long target) {
        if (target == actor) throw new BusinessException(400, "请指定其他成员");
        var roles = jdbc.queryForList("SELECT role FROM sect_members WHERE sect_id = ? AND player_id = ?",
                String.class, sectId, target);
        if (roles.isEmpty()) throw new BusinessException(404, "该角色不是本宗成员");
        return roles.getFirst();
    }

    public SectMe kick(long playerId) {
        var actor = access.lockCurrent();
        var sect = lockMine(actor);
        sect.requireManager();
        String role = targetRole(sect.id(), actor.getId(), playerId);
        if ("LEADER".equals(role) || ("ELDER".equals(sect.role()) && !"DISCIPLE".equals(role)))
            throw new BusinessException(403, "无权逐出该成员");
        lockExtra(playerId);
        remove(sect.id(), playerId);
        mail.sendNotice(playerId, "宗门除名", "你已被逐出【" + sect.name() + "】。");
        support.changed(sect.id(), "KICKED", playerId);
        return queries.mine(actor.getId());
    }

    public SectMe leave() {
        var actor = access.lockCurrent();
        var sect = lockMine(actor);
        if ("LEADER".equals(sect.role())) throw new BusinessException(409, "宗主请先禅让或解散宗门");
        remove(sect.id(), actor.getId());
        support.changed(sect.id(), "LEFT", actor.getId());
        return queries.mine(actor.getId());
    }

    private void remove(long sectId, long playerId) {
        jdbc.update("DELETE FROM sect_members WHERE sect_id = ? AND player_id = ?", sectId, playerId);
        support.sync(playerId);
    }

    public SectMe settings(String name, String joinMode, String notice) {
        var actor = access.lockCurrent();
        var sect = lockMine(actor);
        sect.requireLeader();
        if (name == null && joinMode == null && notice == null) throw new BusinessException(400, "请提供要修改的设置");
        String newName = name == null ? sect.name() : text(actor, ModerationScene.SECT_NAME, name, 2, 12);
        String newMode = joinMode == null ? null : mode(joinMode);
        String newNotice = notice == null ? null : text(actor, ModerationScene.SECT_NOTICE, notice, 0, 300);
        List<Long> renamed = newName.equals(sect.name()) ? List.of() : support.lockMembers(sect.id());
        try {
            jdbc.update("""
                    UPDATE sects SET name = ?, join_mode = coalesce(?, join_mode), notice = coalesce(?, notice),
                        version = version + 1 WHERE id = ?
                    """, newName, newMode, newNotice, sect.id());
        } catch (DuplicateKeyException duplicate) {
            throw new BusinessException(409, "宗门名已被使用");
        }
        renamed.forEach(support::sync);
        support.changed(sect.id(), "SETTINGS");
        return queries.mine(actor.getId());
    }

    public SectMe disband() {
        var actor = access.lockCurrent();
        var sect = lockMine(actor);
        sect.requireLeader();
        var members = support.lockMembers(sect.id());
        // V4 cascades both membership and applications. Capture recipients before the delete.
        jdbc.update("DELETE FROM sects WHERE id = ?", sect.id());
        for (long member : members) {
            support.sync(member);
            mail.sendNotice(member, "宗门解散", "【" + sect.name() + "】已由宗主解散。");
        }
        support.changed(sect.id(), "DISBANDED", members.stream().mapToLong(Long::longValue).toArray());
        return queries.mine(actor.getId());
    }

    private void join(long sectId, long playerId, String role, Instant now) {
        // A member row is deleted on exit. Preserve today's check-in across a change of sect.
        LocalDate today = now.atZone(SectQueries.SHANGHAI).toLocalDate();
        jdbc.update("""
                INSERT INTO sect_members(sect_id, player_id, role, custom_title, joined_at, last_checkin_date)
                VALUES (?, ?, ?, ?, ?, CASE WHEN EXISTS (
                    SELECT 1 FROM economy_logs WHERE player_id = ? AND source_type = 'SECT_CHECKIN'
                        AND created_at >= ? AND created_at < ?
                ) THEN CAST(? AS date) END)
                """, sectId, playerId, role, title(role), Timestamp.from(now), playerId,
                Timestamp.from(today.atStartOfDay(SectQueries.SHANGHAI).toInstant()),
                Timestamp.from(today.plusDays(1).atStartOfDay(SectQueries.SHANGHAI).toInstant()), today);
        var cancelled = jdbc.queryForList("""
                UPDATE sect_applications SET status = 'CANCELLED', handled_at = ?
                WHERE player_id = ? AND status = 'PENDING' RETURNING sect_id
                """, Long.class, Timestamp.from(now), playerId);
        support.sync(playerId);
        for (long other : cancelled) if (other != sectId) support.changed(other, "APPLICATION_CANCELLED");
    }

    private void audit(long playerId, long sectId, String source, int stones, int exp, Instant now) {
        jdbc.update("""
                INSERT INTO economy_logs(player_id, source_type, delta_stones, item_changes, created_at)
                VALUES (?, ?, ?, jsonb_build_array(jsonb_build_object('sectId', ?, 'exp', ?)), ?)
                """, playerId, source, stones, sectId, exp, Timestamp.from(now));
    }

    private void requireUnaffiliated(long playerId) {
        if (jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM sect_members WHERE player_id = ?)", Boolean.class, playerId))
            throw new BusinessException(409, "角色已有宗门");
    }

    private void requireSpace(long sectId) {
        if (!jdbc.queryForObject("""
                SELECT (SELECT count(*) FROM sect_members WHERE sect_id = s.id) < s.member_cap FROM sects s WHERE s.id = ?
                """, Boolean.class, sectId)) throw new BusinessException(409, "宗门人数已满");
    }

    private record LockedSect(long id, String name, int vein, String role) {
        void requireLeader() {
            if (!"LEADER".equals(role)) throw new BusinessException(403, "仅宗主可操作");
        }
        void requireManager() {
            if ("DISCIPLE".equals(role)) throw new BusinessException(403, "仅宗主或长老可操作");
        }
    }

    private LockedSect lockMine(PlayerEntity actor) {
        var rows = jdbc.query("""
                SELECT s.id, s.name, s.spirit_vein_level, m.role FROM sects s
                JOIN sect_members m ON m.sect_id = s.id WHERE m.player_id = ? FOR UPDATE OF s
                """, (rs, row) -> new LockedSect(rs.getLong("id"), rs.getString("name"),
                rs.getInt("spirit_vein_level"), rs.getString("role")), actor.getId());
        if (rows.isEmpty()) throw new BusinessException(409, "尚未加入宗门");
        return rows.getFirst();
    }

    // Death and other writers may hold a player while waiting for this sect. Never wait in reverse order.
    private void lockExtra(long playerId) {
        if (support.lockPlayers("SELECT id FROM players WHERE id = ? FOR NO KEY UPDATE NOWAIT", playerId).isEmpty())
            throw new BusinessException(409, "角色已不存在");
    }

    private static String mode(String value) {
        if (!"APPROVAL".equals(value) && !"OPEN".equals(value)) throw new BusinessException(400, "入宗方式无效");
        return value;
    }

    private String text(PlayerEntity author, ModerationScene scene, String input, int min, int max) {
        String value = input == null ? "" : input.strip();
        int length = value.codePointCount(0, value.length());
        if (length < min || length > max || value.codePoints().anyMatch(Character::isISOControl))
            throw new BusinessException(400, "文本须为 " + min + " 至 " + max + " 个字符且不能包含控制字符");
        if (!value.isEmpty()) moderation.check(author.getUserId(), author.getId(), scene, value);
        return value;
    }
}
