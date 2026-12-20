package com.wangchen.alchemy;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.alchemy.AlchemyCatalog.Question;
import com.wangchen.chat.SystemMessageService;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.player.PlayerAccess;
import com.wangchen.player.PlayerEntity;
import com.wangchen.sect.SectSupport;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class AlchemyExamService {
    private static final Duration DURATION = Duration.ofMinutes(10);
    private static final Duration COOLDOWN = Duration.ofMinutes(5);
    private final JdbcTemplate jdbc;
    private final PlayerAccess access;
    private final SectSupport sects;
    private final SystemMessageService system;
    private final TimeProvider time;
    private final ObjectMapper json;
    private final AlchemyCatalog catalog;

    public AlchemyExamService(JdbcTemplate jdbc, PlayerAccess access, SectSupport sects, SystemMessageService system,
                              TimeProvider time, ObjectMapper json, AlchemyCatalog catalog) {
        this.jdbc = jdbc;
        this.access = access;
        this.sects = sects;
        this.system = system;
        this.time = time;
        this.json = json;
        this.catalog = catalog;
    }

    public record AlchemyStatus(String alchemyRank, Instant cooldownUntil, Long activeExamId, Instant expiresAt, String nextRank, int requiredRealmOrder, int successBonus, int critBonus, int feeDiscount) {}
    public record AlchemyQuestion(String category, String question, List<String> options) {}
    public record AlchemyPaper(long examId, String targetRank, Instant expiresAt, List<AlchemyQuestion> questions) {}
    public record AlchemyFeedback(boolean correct, String explanation) {}
    public record AlchemyGrade(long examId, boolean passed, int generalScore, int equationScore, int totalScore,
                               String alchemyRank, Instant cooldownUntil, List<AlchemyFeedback> results) {}

    public AlchemyStatus status() {
        var player = access.lockCurrent();
        return status(player.getId(), time.now());
    }

    private AlchemyStatus status(long playerId, Instant now) {
        jdbc.update("""
                UPDATE alchemy_exams SET status='EXPIRED'
                WHERE player_id=? AND status='IN_PROGRESS' AND expires_at <= ?
                """, playerId, Timestamp.from(now));
        return jdbc.queryForObject("""
                SELECT p.alchemy_rank, e.id, e.expires_at,
                       (SELECT max(submitted_at) FROM alchemy_exams WHERE player_id=p.id AND status='FAILED') AS failed
                FROM players p LEFT JOIN alchemy_exams e ON e.player_id=p.id AND e.status='IN_PROGRESS'
                WHERE p.id=? ORDER BY e.id DESC LIMIT 1
                """, (rs, row) -> {
            Timestamp failed = rs.getTimestamp("failed");
            Instant until = failed == null ? null : failed.toInstant().plus(COOLDOWN);
            Timestamp expires = rs.getTimestamp("expires_at");
            var rank = AlchemyRank.valueOf(rs.getString("alchemy_rank"));
            var next = rank.next();
            return new AlchemyStatus(rank.name(), until != null && until.isAfter(now) ? until : null,
                    rs.getObject("id", Long.class), expires == null ? null : expires.toInstant(),
                    next == null ? null : next.name(), next == null ? 0 : next.realm, rank.success, rank.crit, rank.discount);
        }, playerId);
    }

    public AlchemyPaper start() { return startFor(null); }

    public AlchemyPaper startFor(String requested) {
        var player = access.lockCurrent();
        access.requireNoBattle(player);
        Instant now = time.now();
        var status = status(player.getId(), now);
        var target = AlchemyRank.valueOf(status.alchemyRank()).exam(requested, player.getRealmOrder());
        if (status.cooldownUntil() != null) throw new BusinessException(409, "考核冷却中，请稍后重试");
        if (status.activeExamId() != null) {
            String snapshot = jdbc.queryForObject("SELECT questions_snapshot FROM alchemy_exams WHERE id=? AND player_id=? AND target_rank=?",
                    String.class, status.activeExamId(), player.getId(), target.name());
            return paper(status.activeExamId(), target.name(), status.expiresAt(), read(snapshot));
        }
        var questions = catalog.draw(target);
        Instant expires = now.plus(DURATION).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        long id = jdbc.queryForObject("""
                INSERT INTO alchemy_exams(player_id,target_rank,questions_snapshot,expires_at,created_at)
                VALUES (?,?,CAST(? AS jsonb),?,?) RETURNING id
                """, Long.class, player.getId(), target.name(), json.valueToTree(questions).toString(), Timestamp.from(expires), Timestamp.from(now));
        return paper(id, target.name(), expires, questions);
    }

    private static AlchemyPaper paper(long id, String rank, Instant expires, List<Question> rows) {
        List<AlchemyQuestion> questions = new ArrayList<>(10);
        for (int i = 0; i < rows.size(); i++) {
            Question q = rows.get(i);
            questions.add(new AlchemyQuestion(i < 5 ? "generalChemistry" : "chemicalEquations", q.question(), q.options()));
        }
        return new AlchemyPaper(id, rank, expires, questions);
    }

    private List<Question> read(String snapshot) {
        try {
            Question[] questions = json.readValue(snapshot, Question[].class);
            if (questions.length != 10) throw new IllegalStateException("试卷题目数量异常");
            return List.of(questions);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("考核快照无效", error);
        }
    }

    private record Exam(String rank, String status, Instant expiresAt, String snapshot) {}
    private static final class Expired extends BusinessException {
        Expired() { super(409, "试卷已超时，请重新开考"); }
    }

    // A timeout commits only the EXPIRED transition. All grading and certification failures roll back.
    @Transactional(noRollbackFor = Expired.class)
    public AlchemyGrade submit(long examId, List<Integer> answers) {
        if (examId <= 0 || answers == null || answers.size() != 10
                || answers.stream().anyMatch(a -> a == null || a < 0 || a > 3))
            throw new BusinessException(400, "请按顺序提交十个 0 至 3 的选项下标");
        var player = access.lockCurrent();
        var rows = jdbc.query("""
                SELECT target_rank, status, expires_at, questions_snapshot FROM alchemy_exams
                WHERE id=? AND player_id=? FOR UPDATE
                """, (rs, row) -> new Exam(rs.getString("target_rank"), rs.getString("status"), rs.getTimestamp("expires_at").toInstant(),
                rs.getString("questions_snapshot")), examId, player.getId());
        if (rows.isEmpty()) throw new BusinessException(404, "试卷不存在");
        Exam exam = rows.getFirst();
        if (!"IN_PROGRESS".equals(exam.status())) throw new BusinessException(409, "试卷已结束");
        Instant now = time.now();
        if (!exam.expiresAt().isAfter(now)) {
            jdbc.update("UPDATE alchemy_exams SET status='EXPIRED' WHERE id=?", examId);
            throw new Expired();
        }
        List<Question> questions = read(exam.snapshot());
        int general = 0, equations = 0;
        List<AlchemyFeedback> feedback = new ArrayList<>(10);
        for (int i = 0; i < questions.size(); i++) {
            Question question = questions.get(i);
            boolean correct = answers.get(i) == question.answerIndex();
            if (correct) {
                if (i < 5) general++;
                else equations++;
            }
            feedback.add(new AlchemyFeedback(correct, question.explanation()));
        }
        int total = general + equations;
        boolean passed = total >= 8 && general >= 3 && equations >= 3;
        jdbc.update("""
                UPDATE alchemy_exams SET status=?, general_score=?, equation_score=?, total_score=?, submitted_at=?
                WHERE id=?
                """, passed ? "PASSED" : "FAILED", general, equations, total, Timestamp.from(now), examId);
        if (passed) certify(player, AlchemyRank.valueOf(player.getAlchemyRank()).exam(exam.rank(), player.getRealmOrder()));
        return new AlchemyGrade(examId, passed, general, equations, total, passed ? exam.rank() : player.getAlchemyRank(),
                passed ? null : now.plus(COOLDOWN), List.copyOf(feedback));
    }

    private void certify(PlayerEntity player, AlchemyRank rank) {
        int changed = jdbc.update("UPDATE players SET alchemy_rank=? WHERE id=? AND alchemy_rank=?", rank.name(), player.getId(), player.getAlchemyRank());
        if (changed != 1) throw new BusinessException(409, "炼丹师阶位已变化");
        sects.sync(player.getId());
        String message = "【丹道初成】道友【" + player.getDaoName() + "】格物致知，通过炼丹师考核，获授「" + rank.title + "」身份！";
        system.announce(message);
        for (long sectId : jdbc.queryForList("SELECT sect_id FROM sect_members WHERE player_id=?", Long.class, player.getId())) {
            sects.announce(sectId, message);
            sects.changed(sectId, "ALCHEMY_CERTIFIED");
        }
    }
}
