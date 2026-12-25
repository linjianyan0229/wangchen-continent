package com.wangchen.tower;

import com.wangchen.battle.BattleSnapshotSimulator.BattleRound;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wangchen.battle.BattleSnapshotSimulator;
import com.wangchen.chat.SystemMessageService;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.item.ItemGrantService;
import com.wangchen.mail.MailService;
import com.wangchen.item.ItemGrantService.StoredItem;
import com.wangchen.player.PlayerAccess;
import com.wangchen.player.PlayerEntity;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.WeekFields;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TowerService {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final int MAX_DAILY = 15;
    private final JdbcTemplate jdbc;
    private final PlayerAccess access;
    private final GameDataRegistry data;
    private final BattleSnapshotSimulator battles;
    private final ItemGrantService grants;
    private final MailService mail;
    private final SystemMessageService announcements;
    private final ObjectMapper mapper;
    private final TimeProvider time;

    public TowerService(JdbcTemplate jdbc, PlayerAccess access, GameDataRegistry data, BattleSnapshotSimulator battles,
                        ItemGrantService grants, MailService mail, SystemMessageService announcements, ObjectMapper mapper, TimeProvider time) {
        this.jdbc = jdbc; this.access = access; this.data = data; this.battles = battles;
        this.grants = grants; this.mail = mail; this.announcements = announcements; this.mapper = mapper; this.time = time;
    }

    public record GuardPreview(int floor, String name, String portrait, boolean boss, boolean greatBoss) {}
    public record TowerStatus(int bestFloor, int weeklyFloor, int nextFloor, int dailyAttempts,
                              int maxDailyAttempts, String weekKey, GuardPreview nextGuardPreview,
                              List<WeekRank> weekRankingTop10) {}
    public record TowerResult(boolean victory, int floor, int rounds, List<BattleRound> battleLog,
                              ObjectNode rewards, int bestFloor, int weeklyFloor, int dailyAttempts) {}

    public record WeekRank(String name, int floor) {}
    public record TowerLog(long id, int floor, String weekKey, boolean victory, int rounds, JsonNode rewards, Instant createdAt) {}
    private record Progress(int best, int weekly, int attempts) {}

    private Progress progress(long id, Instant now) {
        String week = weekKey(now);
        var date = now.atZone(ZONE).toLocalDate();
        jdbc.update("""
                INSERT INTO tower_progress(player_id,week_key,attempt_date,updated_at) VALUES(?,?,?,?)
                ON CONFLICT(player_id) DO UPDATE SET
                    weekly_floor=CASE WHEN tower_progress.week_key=excluded.week_key THEN tower_progress.weekly_floor ELSE 0 END,
                    week_key=excluded.week_key, daily_attempts=0, attempt_date=excluded.attempt_date,updated_at=excluded.updated_at
                WHERE tower_progress.attempt_date IS DISTINCT FROM excluded.attempt_date OR tower_progress.week_key<>excluded.week_key
                """, id,week,date,Timestamp.from(now));
        return jdbc.queryForObject("SELECT best_floor,weekly_floor,daily_attempts FROM tower_progress WHERE player_id=?",
                (rs,row) -> new Progress(rs.getInt(1),rs.getInt(2),rs.getInt(3)), id);
    }

    @Transactional
    public TowerStatus status() {
        long playerId = access.currentId();
        Instant now = time.now(); String week = weekKey(now);
        var progress = progress(playerId, now);
        int next = progress.weekly() + 1;
        var ranking = jdbc.query("""
                SELECT p.dao_name,tp.weekly_floor FROM tower_progress tp JOIN players p ON p.id=tp.player_id
                WHERE tp.week_key=? AND tp.weekly_floor>0 ORDER BY tp.weekly_floor DESC,tp.player_id ASC LIMIT 10
                """, (rs,row) -> new WeekRank(rs.getString(1),rs.getInt(2)), week);
        return new TowerStatus(progress.best(), progress.weekly(), next, progress.attempts(), MAX_DAILY, week,
                next <= 100 ? preview(next) : null, ranking);
    }

    @Transactional
    public TowerResult challenge() {
        PlayerEntity player = access.lockCurrent(); access.requireNoBattle(player);
        Instant now = time.now(); String week = weekKey(now); var date = now.atZone(ZONE).toLocalDate();
        var progress = progress(player.getId(), now);
        int weekly = progress.weekly(), best = progress.best(), attempts = progress.attempts();
        if (attempts >= MAX_DAILY) throw new BusinessException(429, "今日锁妖塔首通奖励已领满");
        Integer recent = jdbc.queryForObject("SELECT COUNT(*) FROM tower_challenge_logs WHERE player_id=? AND created_at>?", Integer.class,
                player.getId(), Timestamp.from(now.minusSeconds(3)));
        if (recent != null && recent > 0) throw new BusinessException(429, "挑战过于频繁，请稍候再试");
        if (weekly >= 100) throw new BusinessException(409, "本周已登临锁妖塔绝顶");
        int floor = weekly + 1;
        JsonNode monster = guard(floor);
        var replay = battles.againstMonster(player, monster, 20);
        boolean victory = Integer.valueOf(1).equals(replay.winnerSide());
        ObjectNode reward = mapper.createObjectNode();
        if (victory) {
            double stoneMultiplier = floor % 10 == 0 ? 3 : floor % 5 == 0 ? 2.2 : 1;
            double expMultiplier = floor % 10 == 0 ? 2.5 : floor % 5 == 0 ? 2 : 1;
            long stones = Math.round((30L + floor * 18L) * stoneMultiplier);
            long exp = Math.round((60L + floor * 95L) * expMultiplier);
            String material = floor <= 40 ? (floor % 2 == 0 ? "mat_jade_marrow" : "mat_monster_core")
                    : floor <= 70 ? (floor % 2 == 0 ? "mat_frost_lotus" : "mat_thunder_wood")
                    : (floor % 2 == 0 ? "mat_phoenix_feather" : "mat_immortal_jade");
            var random = ThreadLocalRandom.current();
            int materialCount = floor % 10 == 0 ? 2 : floor % 5 == 0 ? random.nextInt(1,3) : random.nextInt(3) == 0 ? 1 : 0;
            int reforge = floor % 10 == 0 ? 2 : floor % 5 == 0 ? 1 : 0;
            int crystal = floor >= 80 && floor % 10 == 0 ? 1 : 0;
            var changes = mapper.createArrayNode();
            grant(player.getId(), material, materialCount, now, changes);
            grant(player.getId(), "mat_reforge_stone", reforge, now, changes);
            grant(player.getId(), "mat_chaos_crystal", crystal, now, changes);
            jdbc.update("INSERT INTO economy_logs(player_id,source_type,delta_stones,item_changes,created_at) VALUES(?,'TOWER',?,CAST(? AS jsonb),?)",
                    player.getId(),stones,changes.toString(),Timestamp.from(now));
            jdbc.update("UPDATE players SET exp=exp+?,spirit_stones=spirit_stones+?,version=version+1 WHERE id=?", exp,stones,player.getId());
            weekly = floor; attempts++;
            boolean newBest = floor > best;
            if (newBest) best = floor;
            jdbc.update("UPDATE tower_progress SET best_floor=?,weekly_floor=?,daily_attempts=?,attempt_date=?,best_reached_at=CASE WHEN ? THEN ? ELSE best_reached_at END,updated_at=? WHERE player_id=?",
                    best,weekly,attempts,date,newBest,Timestamp.from(now),Timestamp.from(now),player.getId());
            reward.put("spiritStones", stones).put("exp", exp).set("items", changes);
            if (newBest && floor % 10 == 0) {
                String pill = floor == 100 ? "elixir_chaos_all_stat" : "elixir_perm_yuanying";
                List<StoredItem> gifts = new java.util.ArrayList<>();
                gifts.add(new StoredItem("mat_reforge_stone", floor == 100 ? 3 : 1, mapper.createObjectNode()));
                gifts.add(new StoredItem(pill, 1, mapper.createObjectNode()));
                if (floor == 100) gifts.add(new StoredItem("mat_chaos_crystal", 1, mapper.createObjectNode()));
                mail.send(player.getId(), MailService.Type.SYSTEM, "锁妖塔突破礼",
                        "恭喜首次突破第" + floor + "层，里程碑礼匣已送达飞书。",
                        new MailService.Attachments(300L + floor * 25L, gifts));
            }
            if (floor == 100) {
                announcements.announce("【锁妖绝顶】" + player.getDaoName() + " 登临锁妖塔第一百层，名震山海！");
            }
        }
        jdbc.update("INSERT INTO tower_challenge_logs(player_id,floor,week_key,victory,rounds,reward_json,created_at) VALUES(?,?,?,?,?,CAST(? AS jsonb),?)",
                player.getId(), floor, week, victory, replay.rounds(), reward.toString(), Timestamp.from(now));
        return new TowerResult(victory,floor,replay.rounds(),replay.battleLog(),reward,best,weekly,attempts);
    }

    @Transactional(readOnly = true)
    public List<TowerLog> logs() {
        return jdbc.query("""
                SELECT id,floor,week_key,victory,rounds,reward_json,created_at FROM tower_challenge_logs
                WHERE player_id=? ORDER BY created_at DESC,id DESC LIMIT 20
                """, (rs, row) -> {
            try {
                return new TowerLog(rs.getLong(1), rs.getInt(2), rs.getString(3), rs.getBoolean(4),
                        rs.getInt(5), mapper.readTree(rs.getString(6)), rs.getTimestamp(7).toInstant());
            } catch (java.io.IOException e) { throw new IllegalStateException("锁妖塔战报无效", e); }
        }, access.currentId());
    }

    private void grant(long player, String code, int count, Instant now, com.fasterxml.jackson.databind.node.ArrayNode changes) {
        if (count == 0) return;
        grants.grant(player, code, count, now);
        changes.addObject().put("itemCode", code).put("quantity", count);
    }

    private static final String[][] GUARDS = {
            {"demon_wolf","stone_golem","spirit_deer"}, {"thunder_leopard","spirit_deer"},
            {"flame_wyrm","thunder_leopard"}, {"void_sword_spirit","celestial_puppet"},
            {"celestial_puppet","void_phoenix"}};
    private static final String[] BOSSES = {"sword_sovereign","thunder_emperor","ancient_flame_dragon","chaos_demon_lord","chaos_demon_lord"};
    private static final String[] BEASTS = {"vein_tiger","nether_ape","crimson_wyrm","chaos_star_beast"};
    private static final String[] NAMES = {"噬脉玄虎","九幽镇岳魔猿","赤炎煌蛟","混沌星兽"};

    private JsonNode guard(int floor) {
        boolean ten = floor % 10 == 0, five = floor % 5 == 0;
        int tier = (floor - 1) / 20;
        ObjectNode monster;
        if (ten && tier < BEASTS.length) {
            monster = mapper.createObjectNode().put("name", NAMES[tier]).put("portrait", "actors/sect_boss_" + BEASTS[tier] + ".png");
        } else if (five) {
            var boss = data.require("bosses", "boss_" + BOSSES[tier]);
            monster = mapper.createObjectNode().put("name", boss.path("name").asText()).put("portrait", boss.path("portrait").asText());
        } else {
            String[] pool = GUARDS[tier];
            monster = data.require("monsters", "monster_" + pool[(floor - 1) % pool.length]).deepCopy();
        }
        double hp = 95 * Math.pow(1.062, floor - 1) * (ten ? 2.4 : five ? 1.7 : 1);
        double atk = 14 * Math.pow(1.045, floor - 1) * (ten ? 1.35 : five ? 1.18 : 1);
        double def = 5 * Math.pow(1.047, floor - 1) * (ten ? 1.25 : five ? 1.12 : 1);
        monster.put("title", ten ? "大首领" : five ? "镇层首领" : "塔中守卫");
        ObjectNode stats = monster.putObject("baseStats"); stats.put("maxHp", Math.max(1, (int)Math.round(hp)))
                .put("atk", Math.max(1,(int)Math.round(atk))).put("def",Math.max(0,(int)Math.round(def)))
                .put("spd",(int)Math.round(12 + floor * 1.05));
        return monster;
    }

    private GuardPreview preview(int floor) {
        JsonNode monster = guard(floor);
        return new GuardPreview(floor,monster.path("name").asText(),monster.path("portrait").asText(),floor%5==0,floor%10==0);
    }
    private static String weekKey(Instant now) {
        var date=now.atZone(ZONE).toLocalDate(); var wf=WeekFields.ISO;
        return date.get(wf.weekBasedYear())+"-W"+String.format(Locale.ROOT,"%02d",date.get(wf.weekOfWeekBasedYear()));
    }
}
