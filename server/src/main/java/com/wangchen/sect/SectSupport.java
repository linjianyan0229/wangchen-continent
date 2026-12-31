package com.wangchen.sect;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.chat.ChatMessage;
import com.wangchen.chat.ChatMessagePersistence;
import com.wangchen.chat.SystemMessageService;
import com.wangchen.common.TimeProvider;
import com.wangchen.mail.MailService;
import com.wangchen.player.PlayerEntity;
import com.wangchen.common.BusinessException;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessException;
import java.sql.SQLException;
import java.io.IOException;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Shared by membership changes, certification, battle settlement and idle rewards. */
@Component
public class SectSupport {
    public record Level(int level, int cost, int cap, int expPercent, int recoveryPercent) {}
    private static final Level[] LEVELS = load();
    private static Level[] load() {
        try (var in = new ClassPathResource("game-data/sects.json").getInputStream()) {
            var levels = new ObjectMapper().readValue(in, Level[].class);
            if (levels.length != 5) throw new IllegalStateException("灵脉配置须有五级");
            for (int i = 0; i < levels.length; i++) {
                Level row = levels[i];
                if (row.level() != i + 1 || row.cost() < 0 || row.cap() < 1 || row.expPercent() < 0
                        || row.recoveryPercent() < 0) throw new IllegalStateException("无效的灵脉配置");
            }
            return levels;
        } catch (IOException e) { throw new IllegalStateException("无法加载灵脉配置", e); }
    }
    public static Level level(int level) { return LEVELS[level - 1]; }
    public static int vein(JdbcTemplate jdbc, long playerId) {
        Integer value = jdbc.queryForObject("""
                SELECT COALESCE(max(s.spirit_vein_level),0) FROM sect_members m JOIN sects s ON s.id=m.sect_id
                WHERE m.player_id=?
                """, Integer.class, playerId);
        return value == null ? 0 : value;
    }

    private final JdbcTemplate jdbc;
    private final MailService mail;
    private final ApplicationEventPublisher events;
    private final TimeProvider time;
    private final SystemMessageService system;

    public SectSupport(JdbcTemplate jdbc, MailService mail, ApplicationEventPublisher events,
                       TimeProvider time, SystemMessageService system) {
        this.jdbc = jdbc; this.mail = mail; this.events = events; this.time = time; this.system = system;
    }

    public void sync(long playerId) {
        jdbc.update("""
                UPDATE players p SET sect_name=COALESCE(s.name,'散修'), sect_title=
                    CASE WHEN m.role IS NULL AND p.alchemy_rank='NONE' THEN '无门无派'
                         WHEN m.role IS NULL THEN '散修 - '
                         ELSE (CASE m.role WHEN 'LEADER' THEN '宗主' WHEN 'ELDER' THEN '长老' ELSE '内门弟子' END)
                             || CASE WHEN p.alchemy_rank='NONE' THEN '' ELSE '·' END END
                    || CASE p.alchemy_rank WHEN 'JUNIOR_ALCHEMIST' THEN '初级炼丹师'
                           WHEN 'INTERMEDIATE_ALCHEMIST' THEN '中级炼丹师'
                           WHEN 'SENIOR_ALCHEMIST' THEN '高级炼丹师'
                           WHEN 'MASTER_ALCHEMIST' THEN '丹道宗师'
                           WHEN 'GRANDMASTER_ALCHEMIST' THEN '丹圣' ELSE '' END,
                    version=p.version+1
                FROM (SELECT ?::bigint AS id) a LEFT JOIN sect_members m ON m.player_id=a.id
                    LEFT JOIN sects s ON s.id=m.sect_id WHERE p.id=a.id
                """, playerId);
    }

    record Update(long sectId, String reason, long[] extraPlayerIds) {}
    record Announcement(long sectId, ChatMessage message) {}
    public void changed(long sectId, String reason, long... extraPlayerIds) {
        events.publishEvent(new Update(sectId, reason, extraPlayerIds));
    }
    public void announce(long sectId, String text) {
        var message = ChatMessagePersistence.sect(jdbc, sectId, null, "山门传音", text, time.now());
        events.publishEvent(new Announcement(sectId, message));
    }

    List<Long> lockMembers(long sectId) {
        return lockPlayers("""
                SELECT p.id FROM players p JOIN sect_members m ON m.player_id = p.id
                WHERE m.sect_id = ? ORDER BY p.id FOR NO KEY UPDATE OF p NOWAIT
                """, sectId);
    }

    List<Long> lockPlayers(String sql, long id) {
        try {
            return jdbc.queryForList(sql, Long.class, id);
        } catch (DataAccessException error) {
            // Some JDBC translators leave PostgreSQL lock_not_available uncategorized.
            if (error instanceof CannotAcquireLockException ||
                    (error.getMostSpecificCause() instanceof SQLException cause && "55P03".equals(cause.getSQLState())))
                throw new BusinessException(409, "角色操作中，请稍后重试");
            throw error;
        }
    }

    /** Caller already holds the dying player's row. Serialize succession with all membership changes. */
    public void onDeath(PlayerEntity player, String region) {
        long id = player.getId();
        jdbc.update("DELETE FROM sect_applications WHERE player_id=?", id);
        var rows = jdbc.queryForList("""
                SELECT s.id,s.name,s.leader_id FROM sects s JOIN sect_members m ON m.sect_id=s.id
                WHERE m.player_id=? FOR UPDATE OF s
                """, id);
        if (rows.isEmpty()) return;
        var sect = rows.getFirst();
        long sectId = (Long) sect.get("id");
        jdbc.update("DELETE FROM sect_members WHERE player_id=?", id);
        String text = "【仙门哀讯】同门【" + player.getDaoName() + "】于【" + region + "】陨落，香消玉殒。";
        if ((Long) sect.get("leader_id") == id) {
            List<Long> candidates = jdbc.queryForList("""
                    SELECT player_id FROM sect_members WHERE sect_id=?
                    ORDER BY (role='ELDER') DESC, lifetime_contribution DESC, joined_at, player_id LIMIT 1
                    """, Long.class, sectId);
            if (candidates.isEmpty()) {
                jdbc.update("DELETE FROM sects WHERE id=?", sectId);
                system.announce("【香火断绝】宗主【" + player.getDaoName() + "】陨落，【" + sect.get("name") + "】自此消散于望尘山海。");
                return;
            }
            long next = candidates.getFirst();
            var recipients = lockMembers(sectId);
            String name = jdbc.queryForObject("SELECT dao_name FROM players WHERE id=?", String.class, next);
            jdbc.update("UPDATE sects SET leader_id=?,version=version+1 WHERE id=?", next, sectId);
            jdbc.update("UPDATE sect_members SET role='LEADER',custom_title='宗主' WHERE player_id=?", next);
            sync(next);
            text += " 道友【" + name + "】继任宗主。";
            for (long member : recipients)
                mail.sendNotice(member, "宗主传承", text);
        }
        announce(sectId, text);
        changed(sectId, "DEATH");
    }
}
