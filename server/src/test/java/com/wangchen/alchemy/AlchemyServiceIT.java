package com.wangchen.alchemy;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.chat.SystemMessageService;
import com.wangchen.common.BusinessException;
import com.wangchen.common.GlobalExceptionHandler;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.item.ItemGrantService;
import com.wangchen.mail.MailService;
import com.wangchen.sect.SectSupport;
import com.wangchen.player.PlayerAccess;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Uses persisted exam solutions, never the public response, to prepare deterministic answer sheets. */
@SpringJUnitConfig(AlchemyServiceIT.Config.class)
class AlchemyServiceIT {
    private static final String SCHEMA = "alchemy_it_" + UUID.randomUUID().toString().replace("-", "");
    private static final Instant NOW = Instant.parse("2026-12-12T15:59:59Z");
    private static DataSource testDataSource;
    @Autowired JdbcTemplate jdbc;
    @Autowired AlchemyService alchemy;
    @Autowired AlchemyExamService exams;
    @Autowired AlchemyRoll roll;
    @Autowired ObjectMapper json;
    @Autowired GameDataRegistry data;
    @Autowired TimeProvider time;
    private Account leader, member;
    private record Account(long user, long id) {}

    @BeforeEach
    void setup() {
        reset(roll);
        when(time.now()).thenReturn(NOW);
        jdbc.execute("TRUNCATE users, economy_logs, chat_messages CASCADE");
        leader = account("青云");
        member = account("清风");
    }

    @AfterAll
    static void cleanup() {
        if (testDataSource != null) new JdbcTemplate(testDataSource).execute("DROP SCHEMA " + SCHEMA + " CASCADE");
    }

    private Account account(String name) {
        long user = number("INSERT INTO users(username,password_hash) VALUES (?, 'fixture') RETURNING id", name);
        long id = number("""
                INSERT INTO players(user_id, dao_name, spirit_root, realm_code, realm_order, spirit_stones,
                                    hp, max_hp, mp, max_mp, atk, def, spd, idle_region_code)
                VALUES (?, ?, 'WOOD', 'LIANQI_2', 2, 1000, 10, 10, 10, 10, 1, 1, 1, 'wild_bluestone') RETURNING id
                """, user, name);
        return new Account(user, id);
    }

    private long number(String sql, Object... args) { return jdbc.queryForObject(sql, Long.class, args); }

    private <T> T as(Account who, Supplier<T> action) {
        try (var auth = mockStatic(StpUtil.class)) {
            auth.when(StpUtil::getLoginIdAsLong).thenReturn(who.user());
            return action.get();
        }
    }

    private void denied(Account who, int code, Supplier<?> action) {
        assertThatThrownBy(() -> as(who, action)).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getCode()).isEqualTo(code));
    }

    private List<Integer> answers(long examId, int general, int equations) throws Exception {
        JsonNode rows = json.readTree(jdbc.queryForObject("SELECT questions_snapshot FROM alchemy_exams WHERE id=?",
                String.class, examId));
        List<Integer> answers = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            int right = rows.get(i).required("answerIndex").intValue();
            boolean correct = i < 5 ? i < general : i - 5 < equations;
            answers.add(correct ? right : (right + 1) % 4);
        }
        return answers;
    }

    private long sect(int vein) {
        long id = number("INSERT INTO sects(name,leader_id,level,spirit_vein_level) VALUES ('青云宗',?,?,?) RETURNING id",
                leader.id(), vein, vein);
        jdbc.update("INSERT INTO sect_members(sect_id,player_id,role,custom_title) VALUES (?,?,'LEADER','宗主')", id, leader.id());
        return id;
    }

    @Test
    void privateBankIsCompleteAndShuffledSolutionsStillMatchEachPrompt() throws Exception {
        var bundle = data.bundle();
        assertThat(bundle).doesNotContainKeys("alchemy_exam", "generalChemistry", "chemicalEquations");
        try (var in = getClass().getResourceAsStream("/game-data/alchemy_exam.json")) {
            var bank = json.readTree(in);
            var paper = as(leader, exams::start);
            assertThat(paper.expiresAt()).isEqualTo(NOW.plusSeconds(600));
            assertThat(paper.questions()).hasSize(10).extracting(AlchemyExamService.AlchemyQuestion::question)
                    .doesNotHaveDuplicates();
            var key = answers(paper.examId(), 5, 5);
            for (int i = 0; i < 10; i++) {
                var q = paper.questions().get(i);
                assertThat(q.category()).isEqualTo(i < 5 ? "generalChemistry" : "chemicalEquations");
                var section = bank.required(q.category());
                assertThat(section.size()).isGreaterThanOrEqualTo(25);
                var original = section.findParents("question").stream()
                        .filter(row -> row.path("question").asText().equals(q.question())).findFirst().orElseThrow();
                String correct = original.path("options").get(original.path("answerIndex").intValue()).asText();
                assertThat(q.options()).hasSize(4).doesNotHaveDuplicates();
                assertThat(q.options().get(key.get(i))).isEqualTo(correct);
                assertThat(json.writeValueAsString(bundle)).doesNotContain(q.question());
            }
            assertThat(as(leader, exams::start)).isEqualTo(paper);
            assertThat(as(leader, exams::status).activeExamId()).isEqualTo(paper.examId());
            assertThat(number("SELECT count(*) FROM alchemy_exams")).isOne();
        }
    }

    @Test
    void failedAttemptBlocksRetakesForExactlyFiveMinutesAndPassingSyncsSoloRank() throws Exception {
        long id = as(leader, exams::start).examId();
        var key = answers(id, 5, 2);
        denied(member, 404, () -> exams.submit(id, key));
        denied(leader, 400, () -> exams.submit(id, key.subList(0, 9)));
        var failed = as(leader, () -> exams.submit(id, key));
        assertThat(failed.passed()).isFalse();
        assertThat(failed.totalScore()).isEqualTo(7);
        assertThat(failed.results()).hasSize(10).allMatch(r -> !r.explanation().isBlank());
        assertThat(failed.results().stream().filter(AlchemyExamService.AlchemyFeedback::correct).count()).isEqualTo(7);
        assertThat(failed.cooldownUntil()).isEqualTo(NOW.plusSeconds(300));
        denied(leader, 409, () -> exams.submit(id, key));
        when(time.now()).thenReturn(NOW.plusSeconds(299));
        denied(leader, 409, exams::start);
        assertThat(as(leader, exams::status).cooldownUntil()).isEqualTo(failed.cooldownUntil());
        when(time.now()).thenReturn(NOW.plusSeconds(300));
        long retry = as(leader, exams::start).examId();
        assertThat(retry).isNotEqualTo(id);
        var good = answers(retry, 3, 5);
        var grade = as(leader, () -> exams.submit(retry, good));
        assertThat(grade.passed()).isTrue();
        assertThat(grade.generalScore()).isEqualTo(3);
        assertThat(grade.equationScore()).isEqualTo(5);
        assertThat(grade.totalScore()).isEqualTo(8);
        assertThat(as(leader, exams::status).alchemyRank()).isEqualTo("JUNIOR_ALCHEMIST");
        assertThat(jdbc.queryForObject("SELECT sect_title FROM players WHERE id=?", String.class, leader.id()))
                .isEqualTo("散修 - 初级炼丹师");
        denied(leader, 403, exams::start);
        assertThat(number("SELECT count(*) FROM chat_messages WHERE channel='SYSTEM'")).isOne();
        assertThat(number("SELECT count(*) FROM chat_messages WHERE channel='SECT'")).isZero();
    }

    @Test
    void activeBattleBlocksStartAndExactDeadlineExpiresWithoutCertification() throws Exception {
        jdbc.update("UPDATE players SET flags=jsonb_build_object('activeBattleId',1) WHERE id=?", leader.id());
        denied(leader, 409, exams::start);
        jdbc.update("UPDATE players SET flags='{}' WHERE id=?", leader.id());
        var paper = as(leader, exams::start);
        var key = answers(paper.examId(), 5, 5);
        when(time.now()).thenReturn(paper.expiresAt());
        denied(leader, 409, () -> exams.submit(paper.examId(), key));
        assertThat(number("SELECT count(*) FROM alchemy_exams WHERE status='EXPIRED'")).isOne();
        assertThat(as(leader, exams::status).alchemyRank()).isEqualTo("NONE");
        assertThat(number("SELECT count(*) FROM chat_messages")).isZero();
    }

    @Test
    void concurrentSubmissionsCertifyAndAnnounceOnlyOnce() throws Exception {
        long sectId = sect(1);
        long id = as(leader, exams::start).examId();
        var key = answers(id, 5, 3);
        race(() -> exams.submit(id, key));
        assertThat(number("SELECT count(*) FROM alchemy_exams WHERE status='PASSED' AND total_score=8")).isOne();
        assertThat(number("SELECT count(*) FROM chat_messages WHERE channel='SYSTEM'")).isOne();
        assertThat(number("SELECT count(*) FROM chat_messages WHERE channel='SECT' AND target_id=?", sectId)).isOne();
        assertThat(jdbc.queryForObject("SELECT sect_title FROM players WHERE id=?", String.class, leader.id()))
                .isEqualTo("宗主·初级炼丹师");
    }

    private void race(Supplier<?> action) throws Exception {
        var barrier = new CyclicBarrier(2);
        java.util.concurrent.Callable<Integer> attempt = () -> {
            barrier.await(5, TimeUnit.SECONDS);
            try { as(leader, action); return 0; }
            catch (BusinessException e) { return e.getCode(); }
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var left = pool.submit(attempt);
            var right = pool.submit(attempt);
            assertThat(List.of(left.get(10, TimeUnit.SECONDS), right.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(0, 409);
        }
    }

    private void certify() {
        jdbc.update("UPDATE players SET alchemy_rank='JUNIOR_ALCHEMIST' WHERE id=?", leader.id());
    }

    @Test
    void advancedExamsPersistTheirTargetAndUnlockDiscountedChaosRecipesInOrder() throws Exception {
        sect(1);
        certify();
        String mid = "INTERMEDIATE_ALCHEMIST", senior = "SENIOR_ALCHEMIST";
        denied(leader, 403, () -> exams.startFor(mid));
        jdbc.update("UPDATE players SET realm_code='ZHUJI_1',realm_order=5 WHERE id=?", leader.id());
        denied(leader, 409, () -> exams.startFor(senior));
        var paper = as(leader, () -> exams.startFor(mid));
        assertThat(paper.targetRank()).isEqualTo(mid);
        assertThat(as(leader, exams::start)).isEqualTo(paper);
        var key = answers(paper.examId(), 4, 4);
        assertThat(as(leader, () -> exams.submit(paper.examId(), key)).alchemyRank()).isEqualTo(mid);
        denied(leader, 403, () -> exams.startFor(senior));
        denied(leader, 403, () -> alchemy.brew("recipe_raid_immortal_tea"));
        jdbc.update("UPDATE players SET realm_code='HUASHEN_1',realm_order=13 WHERE id=?", leader.id());
        material("mat_chaos_crystal", 3);
        material("mat_thunder_wood", 3);
        material("mat_spirit_dew", 5);
        material("mat_dragon_marrow", 2);
        material("mat_star_sand", 4);
        when(roll.hit(anyInt())).thenReturn(true, false, true, false);
        var tea = as(leader, () -> alchemy.brew("recipe_raid_immortal_tea"));
        assertThat(tea.spiritStones()).isEqualTo(1000 - 306);
        assertThat(tea.effectiveSuccessPercent()).isEqualTo(75);
        assertThat(held("elixir_raid_immortal_tea")).isOne();
        denied(leader, 403, () -> alchemy.brew("recipe_chaos_all_stat"));
        var last = as(leader, () -> exams.startFor(senior));
        var finalKey = answers(last.examId(), 5, 5);
        assertThat(as(leader, () -> exams.submit(last.examId(), finalKey)).alchemyRank()).isEqualTo(senior);
        assertThat(as(leader, exams::status).nextRank()).isEqualTo("MASTER_ALCHEMIST");
        var pill = as(leader, () -> alchemy.brew("recipe_chaos_all_stat"));
        assertThat(pill.spiritStones()).isEqualTo(1000 - 306 - 510);
        assertThat(pill.effectiveSuccessPercent()).isEqualTo(72);
        assertThat(held("elixir_chaos_all_stat")).isOne();
        assertThat(held("mat_chaos_crystal")).isZero();
        assertThat(jdbc.queryForList("SELECT target_rank FROM alchemy_exams WHERE status='PASSED' ORDER BY id", String.class))
                .containsExactly(mid, senior);
        assertThat(jdbc.queryForObject("SELECT sect_title FROM players WHERE id=?", String.class, leader.id()))
                .isEqualTo("宗主·高级炼丹师");
    }

    @Test
    void masterAndSaintCertificationsSyncTitlesAnnouncementsAndRealBrewCosts() throws Exception {
        long sectId = sect(5);
        assertThatThrownBy(() -> jdbc.update("UPDATE players SET alchemy_rank='INVALID' WHERE id=?", leader.id()))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class)
                .hasMessageContaining("ck_players_alchemy_rank");
        jdbc.update("""
                UPDATE players SET alchemy_rank='SENIOR_ALCHEMIST', realm_order=12,
                  realm_code='YUANYING_3',spirit_stones=2000 WHERE id=?
                """, leader.id());
        denied(leader, 409, () -> exams.startFor("GRANDMASTER_ALCHEMIST"));
        denied(leader, 403, () -> alchemy.brew("recipe_dual_supreme"));
        passAdvanced(AlchemyRank.MASTER_ALCHEMIST, sectId);
        denied(leader, 403, exams::start);
        material("mat_immortal_jade", 5);
        material("mat_phoenix_feather", 2);
        material("mat_frost_lotus", 4);
        when(roll.hit(anyInt())).thenReturn(true, false, true, true);
        var master = as(leader, () -> alchemy.brew("recipe_dual_supreme"));
        assertThat(master.spiritStones()).isEqualTo(1674);
        assertThat(master.effectiveSuccessPercent()).isEqualTo(92);
        assertThat(held("elixir_dual_supreme")).isOne();
        assertThat(held("mat_immortal_jade")).isEqualTo(3);
        assertThat(held("mat_phoenix_feather") + held("mat_frost_lotus")).isZero();
        jdbc.update("UPDATE players SET realm_order=14,realm_code='HUASHEN_2' WHERE id=?", leader.id());
        passAdvanced(AlchemyRank.GRANDMASTER_ALCHEMIST, sectId);
        assertThat(as(leader, exams::status).nextRank()).isNull();
        denied(leader, 409, exams::start);
        material("mat_chaos_crystal", 2);
        material("mat_dragon_marrow", 4);
        var saint = as(leader, () -> alchemy.brew("recipe_breakthrough_supreme"));
        assertThat(saint.spiritStones()).isEqualTo(594);
        assertThat(saint.effectiveSuccessPercent()).isEqualTo(80);
        assertThat(held("elixir_breakthrough_supreme")).isEqualTo(2);
        assertThat(held("mat_chaos_crystal") + held("mat_dragon_marrow") + held("mat_immortal_jade")).isZero();
    }

    private void passAdvanced(AlchemyRank target, long sectId) throws Exception {
        var exam = as(leader, () -> exams.startFor(target.name()));
        var key = answers(exam.examId(), 3, 5);
        assertThat(as(leader, () -> exams.submit(exam.examId(), key)).alchemyRank()).isEqualTo(target.name());
        assertThat(jdbc.queryForObject("SELECT sect_title FROM players WHERE id=?", String.class, leader.id()))
                .isEqualTo("宗主·" + target.title);
        assertThat(number("""
                SELECT count(*) FROM chat_messages WHERE content LIKE ?
                AND (channel='SYSTEM' OR (channel='SECT' AND target_id=?))
                """, "%" + target.title + "%", sectId)).isEqualTo(2);
    }

    private void material(String code, int quantity) {
        jdbc.update("INSERT INTO player_items(player_id,item_code,category,quantity) VALUES (?,?,'MATERIAL',?)",
                leader.id(), code, quantity);
    }

    private long held(String code) {
        return number("SELECT coalesce(sum(quantity),0) FROM player_items WHERE player_id=? AND item_code=? AND status='BAG'",
                leader.id(), code);
    }

    private void ingredients() {
        material("mat_spirit_herb", 1);
        material("mat_spirit_herb", 1);
        material("mat_spirit_dew", 1);
        material("mat_monster_core", 1);
    }

    private AlchemyService.AlchemyBrewResult brew() { return alchemy.brew("recipe_hp_small"); }

    @Test
    void berserkUsesOnlyThreeMidTierIngredients() {
        certify();
        jdbc.update("UPDATE players SET realm_code='ZHUJI_2',realm_order=6 WHERE id=?", leader.id());
        material("mat_earth_ember", 3);
        material("mat_thunder_wood", 2);
        material("mat_monster_core", 3);
        when(roll.hit(anyInt())).thenReturn(true, false);
        assertThat(as(leader, () -> alchemy.brew("recipe_battle_berserk")).success()).isTrue();
        assertThat(held("elixir_battle_berserk")).isOne();
        assertThat(held("mat_earth_ember") + held("mat_thunder_wood") + held("mat_monster_core")).isZero();
    }

    @Test
    void recipesAndGateChecksUseServerState() {
        denied(leader, 403, this::brew);
        certify();
        denied(leader, 400, () -> alchemy.brew("unknown"));
        denied(leader, 403, () -> alchemy.brew("recipe_breakthrough"));
        var book = as(leader, alchemy::recipes);
        assertThat(book).hasSize(142);
        var original = book.subList(0, 42);
        assertThat(original).extracting(AlchemyService.AlchemyRecipe::spiritStones).containsExactly(
                8, 10, 18, 80, 35, 40, 90, 240, 520, 1200, 30, 30, 75, 75, 160, 20, 45, 120, 180, 360, 680,
                120, 130, 340, 360, 95, 260, 280, 320, 65, 28, 42, 95, 110, 260, 420, 480, 560, 620, 1800, 780, 1400);
        assertThat(original).extracting(AlchemyService.AlchemyRecipe::successPercent).containsExactly(
                90, 90, 85, 75, 85, 85, 80, 70, 62, 55, 85, 85, 80, 80, 75, 88, 82, 76, 72, 68, 60,
                80, 80, 70, 70, 80, 74, 72, 72, 82, 86, 84, 80, 78, 72, 66, 68, 64, 64, 52, 60, 56);
        assertThat(original).extracting(AlchemyService.AlchemyRecipe::critPercent).containsExactly(
                15, 15, 12, 10, 15, 15, 12, 10, 8, 6, 12, 12, 10, 10, 10, 15, 12, 10, 10, 10, 8,
                12, 12, 10, 10, 12, 10, 10, 10, 12, 14, 14, 12, 12, 10, 8, 10, 8, 8, 6, 8, 6);
        for (var r : book) assertThat(r.materials()).hasSize(3).extracting(AlchemyCatalog.AlchemyMaterial::itemCode)
                .doesNotHaveDuplicates();
        sect(5);
        var boosted = as(leader, alchemy::recipes);
        assertThat(boosted).hasSize(142).allSatisfy(r ->
                assertThat(r.effectiveSuccessPercent()).as(r.code()).isEqualTo(Math.min(98, r.successPercent() + 10)));
        assertThat(boosted.subList(0, 42)).extracting(AlchemyService.AlchemyRecipe::effectiveSuccessPercent)
                .containsExactly(98, 98, 95, 85, 95, 95, 90, 80, 72, 65, 95, 95, 90, 90, 85, 98, 92, 86, 82, 78, 70,
                        90, 90, 80, 80, 90, 84, 82, 82, 92, 96, 94, 90, 88, 82, 76, 78, 74, 74, 62, 70, 66);
        ingredients();
        jdbc.update("UPDATE players SET spirit_stones=7 WHERE id=?", leader.id());
        denied(leader, 409, this::brew);
        assertThat(held("mat_spirit_herb")).isEqualTo(2);
        assertThat(number("SELECT count(*) FROM economy_logs")).isZero();
    }

    @Test
    void missingThirdMaterialRollsBackEarlierStacksAndDoesNotConsumeListedGoods() {
        certify();
        ingredients();
        jdbc.update("UPDATE player_items SET status='LISTED' WHERE item_code='mat_monster_core'");
        denied(leader, 409, this::brew);
        assertThat(held("mat_spirit_herb")).isEqualTo(2);
        assertThat(held("mat_spirit_dew")).isOne();
        assertThat(number("SELECT spirit_stones FROM players WHERE id=?", leader.id())).isEqualTo(1000);
        assertThat(number("SELECT count(*) FROM economy_logs")).isZero();
    }

    @Test
    void failureConsumesMaterialsOnlyAndAwardsExperience() {
        certify();
        ingredients();
        when(roll.hit(anyInt())).thenReturn(false);
        var result = as(leader, this::brew);
        assertThat(result.success()).isFalse();
        assertThat(result.quantity()).isZero();
        assertThat(number("SELECT exp FROM players WHERE id=?", leader.id())).isEqualTo(5);
        assertThat(number("SELECT spirit_stones FROM players WHERE id=?", leader.id())).isEqualTo(1000);
        assertThat(number("SELECT count(*) FROM player_items")).isZero();
        assertThat(number("SELECT count(*) FROM economy_logs WHERE source_type='ALCHEMY' AND delta_stones=0")).isOne();
    }

    @Test
    void twoConcurrentBrewsCanOnlySpendOneSetOfMaterials() throws Exception {
        certify();
        ingredients();
        sect(1);
        when(roll.hit(92)).thenReturn(true);
        when(roll.hit(15)).thenReturn(false);
        race(this::brew);
        assertThat(held("elixir_hp_small")).isOne();
        assertThat(number("SELECT count(*) FROM player_items WHERE category='MATERIAL'")).isZero();
        assertThat(number("SELECT spirit_stones FROM players WHERE id=?", leader.id())).isEqualTo(992);
        assertThat(number("SELECT count(*) FROM economy_logs WHERE source_type='ALCHEMY' AND delta_stones=-8")).isOne();
    }

    @Test
    void criticalSuccessDoublesOnlyOutputAndRecordsAllDeltas() {
        certify();
        ingredients();
        material("mat_spirit_dew", 3);
        when(roll.hit(anyInt())).thenReturn(true);
        var result = as(leader, this::brew);
        assertThat(result.critical()).isTrue();
        assertThat(result.quantity()).isEqualTo(2);
        assertThat(held("elixir_hp_small")).isEqualTo(2);
        assertThat(held("mat_spirit_dew")).isEqualTo(3);
        assertThat(result.spiritStones()).isEqualTo(992);
        assertThat(number("""
                SELECT count(*) FROM economy_logs WHERE source_type='ALCHEMY' AND delta_stones=-8
                    AND jsonb_array_length(item_changes)=4 AND (item_changes->3->>'quantity')::int=2
                """)).isOne();
    }

    @Test
    void httpPaperContainsNoSolutionsAndOnlyAcceptsCompleteIntegerAnswers() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new AlchemyController(exams, alchemy))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        try (var auth = mockStatic(StpUtil.class)) {
            auth.when(StpUtil::getLoginIdAsLong).thenReturn(leader.user());
            mvc.perform(post("/api/alchemy/brew").contentType(MediaType.APPLICATION_JSON).content("""
                    {"recipeCode":"recipe_hp_small"}
                    """)).andExpect(status().isForbidden());
            var response = mvc.perform(post("/api/alchemy/exam/start")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.questions.length()").value(10))
                    .andExpect(jsonPath("$..answerIndex").doesNotExist()).andExpect(jsonPath("$..explanation").doesNotExist())
                    .andReturn().getResponse();
            long id = json.readTree(response.getContentAsByteArray()).path("data").required("examId").longValue();
            for (String invalid : List.of("1.25", "4", "null", "-1", "\"1\"")) {
                mvc.perform(post("/api/alchemy/exam/submit").contentType(MediaType.APPLICATION_JSON).content("""
                        {"examId":%d,"answers":[0,1,2,3,0,1,2,3,0,%s]}
                        """.formatted(id, invalid))).andExpect(status().isBadRequest());
            }
            var request = new AlchemyController.AlchemySubmission(id, answers(id, 4, 4));
            mvc.perform(post("/api/alchemy/exam/submit").contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(request))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.passed").value(true)).andExpect(jsonPath("$.data.totalScore").value(8));
            mvc.perform(get("/api/alchemy/status")).andExpect(jsonPath("$.data.alchemyRank").value("JUNIOR_ALCHEMIST"));
            mvc.perform(get("/api/alchemy/recipes")).andExpect(jsonPath("$.data.length()").value(142));
        }
    }

    @Configuration
    @EnableTransactionManagement
    @Import({PlayerAccess.class, GameDataRegistry.class, ItemGrantService.class, MailService.class,
            SystemMessageService.class, SectSupport.class, AlchemyCatalog.class, AlchemyService.class, AlchemyExamService.class})
    static class Config {
        @Bean DataSource dataSource() throws Exception {
            String url = System.getenv().getOrDefault("TEST_DATABASE_URL", "jdbc:postgresql://127.0.0.1:55432/wangchen_test");
            if (!url.startsWith("jdbc:postgresql://")) throw new IllegalStateException("Expected PostgreSQL _test URL");
            URI target = URI.create(url.substring(5));
            if (target.getHost() == null || target.getUserInfo() != null || target.getFragment() != null
                    || target.getQuery() != null || !target.getPath().matches("/[A-Za-z0-9_]+_test")) {
                throw new IllegalStateException("Integration tests require a plain PostgreSQL _test URL");
            }
            String password = System.getenv("TEST_DATABASE_PASSWORD");
            if (password == null || password.isBlank()) throw new IllegalStateException("TEST_DATABASE_PASSWORD required");
            String username = System.getenv().getOrDefault("TEST_DATABASE_USERNAME", "wangchen");
            DriverManagerDataSource base = new DriverManagerDataSource(url, username, password);
            try (var connection = base.getConnection(); var statement = connection.createStatement();
                 var rows = statement.executeQuery("SELECT current_database()")) {
                if (!rows.next() || !rows.getString(1).matches("[A-Za-z0-9_]+_test")) {
                    throw new IllegalStateException("Actual database must end in _test");
                }
            }
            Flyway.configure().dataSource(base).schemas(SCHEMA).defaultSchema(SCHEMA).load().migrate();
            testDataSource = new DriverManagerDataSource(url + "?currentSchema=" + SCHEMA, username, password);
            return testDataSource;
        }
        @Bean JdbcTemplate jdbc(DataSource source) { return new JdbcTemplate(source); }
        @Bean DataSourceTransactionManager transactionManager(DataSource source) { return new DataSourceTransactionManager(source); }
        @Bean TransactionTemplate transactions(DataSourceTransactionManager manager) { return new TransactionTemplate(manager); }
        @Bean ObjectMapper mapper() { return new ObjectMapper(); }
        @Bean TimeProvider time() { return mock(TimeProvider.class); }
        @Bean AlchemyRoll roll() { return mock(AlchemyRoll.class); }
    }
}
