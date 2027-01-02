package com.wangchen.dungeon;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.battle.BattleSnapshotSimulator;
import com.wangchen.battle.BattleSnapshotSimulator.BattleRound;
import com.wangchen.chat.SystemMessageService;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.gamedata.GameDataRegistry.ReadView;
import com.wangchen.idle.StaminaSettings;
import com.wangchen.item.ItemGrantService;
import com.wangchen.item.ItemGrantService.StoredItem;
import com.wangchen.mail.MailService;
import com.wangchen.player.PlayerAccess;
import com.wangchen.player.PlayerEntity;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SoloDungeonService {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final int COOLDOWN_SECONDS = 3;
    private static final SoloDungeonReward NO_REWARD = new SoloDungeonReward(0, 0, List.of());
    private final JdbcTemplate jdbc;
    private final PlayerAccess access;
    private final GameDataRegistry data;
    private final BattleSnapshotSimulator battles;
    private final StaminaSettings stamina;
    private final ItemGrantService grants;
    private final MailService mail;
    private final SystemMessageService announcements;
    private final ObjectMapper mapper;
    private final TimeProvider time;

    public SoloDungeonService(JdbcTemplate jdbc, PlayerAccess access, GameDataRegistry data,
                              BattleSnapshotSimulator battles, StaminaSettings stamina, ItemGrantService grants,
                              MailService mail, SystemMessageService announcements, ObjectMapper mapper, TimeProvider time) {
        this.jdbc = jdbc;
        this.access = access;
        this.data = data;
        this.battles = battles;
        this.stamina = stamina;
        this.grants = grants;
        this.mail = mail;
        this.announcements = announcements;
        this.mapper = mapper;
        this.time = time;
    }

    public record SoloDungeonProgress(boolean firstCleared, Integer bestRounds, int totalClears,
                           int dailyAttempts, int dailyExtra, int dailyLimit, long passOwned) {}
    public record SoloDungeonStatus(JsonNode dungeon, SoloDungeonProgress progress) {}
    public record SoloDungeonDrop(String itemCode, int quantity) {}
    public record SoloDungeonReward(long exp, long spiritStones, List<SoloDungeonDrop> items) {}
    public record SoloDungeonWaveReplay(String name, boolean victory, int rounds, List<BattleRound> battleLog) {}
    public record SoloDungeonResult(String dungeonCode, boolean victory, boolean sweep, int wavesCleared, int rounds,
                         List<SoloDungeonWaveReplay> waves, SoloDungeonReward rewards, boolean firstClear, SoloDungeonProgress progress) {}
    public record SoloDungeonLog(long id, String dungeonCode, boolean victory, boolean sweep, int wavesCleared,
                      int rounds, SoloDungeonReward rewards, Instant createdAt) {}

    private record SavedProgress(boolean firstCleared, Integer bestRounds, int totalClears,
                                 int dailyAttempts, int dailyExtra, LocalDate attemptDate) {
        static SavedProgress empty(LocalDate today) {
            return new SavedProgress(false, null, 0, 0, 0, today);
        }

        SavedProgress on(LocalDate today) {
            if (today.equals(attemptDate)) return this;
            return new SavedProgress(firstCleared, bestRounds, totalClears, 0, 0, today);
        }

        SavedProgress withClear(boolean sweep, int rounds) {
            Integer best = bestRounds;
            if (!sweep && (best == null || rounds < best)) best = rounds;
            return new SavedProgress(true, best, totalClears + 1, dailyAttempts + 1, dailyExtra, attemptDate);
        }

        SavedProgress withExtra() {
            return new SavedProgress(firstCleared, bestRounds, totalClears, dailyAttempts, dailyExtra + 1, attemptDate);
        }
    }

    @Transactional(readOnly = true)
    public List<SoloDungeonStatus> list() {
        long id = access.currentId();
        LocalDate today = today(time.now());
        Map<String, SavedProgress> progress = new HashMap<>();
        jdbc.query("SELECT * FROM solo_dungeon_progress WHERE player_id=?",
                rs -> { progress.put(rs.getString("dungeon_code"), readProgress(rs).on(today)); }, id);
        Map<String, Long> passes = new HashMap<>();
        jdbc.query("""
                SELECT item_code,SUM(quantity) AS quantity FROM player_items
                WHERE player_id=? AND category='TOKEN' AND status='BAG' GROUP BY item_code
                """, rs -> { passes.put(rs.getString("item_code"), rs.getLong("quantity")); }, id);
        var result = new ArrayList<SoloDungeonStatus>();
        for (JsonNode dungeon : data.readView().collection("solo_dungeons")) {
            String code = dungeon.path("code").asText();
            result.add(new SoloDungeonStatus(dungeon, describe(dungeon, progress.getOrDefault(code, SavedProgress.empty(today)),
                    passes.getOrDefault(passCode(dungeon), 0L))));
        }
        return List.copyOf(result);
    }

    @Transactional
    public SoloDungeonResult challenge(String code) {
        return play(code, false);
    }

    @Transactional
    public SoloDungeonResult sweep(String code) {
        return play(code, true);
    }

    private SoloDungeonResult play(String code, boolean sweep) {
        PlayerEntity player = access.lockCurrent();
        access.requireNoBattle(player);
        ReadView view = data.readView();
        JsonNode dungeon = requireUnlocked(view, player, code);
        long id = player.getId();
        Instant now = time.now();
        SavedProgress progress = progress(id, code, today(now));
        if (sweep && !progress.firstCleared()) throw new BusinessException(409, "首次通关后才能扫荡");
        if (progress.dailyAttempts() >= dailyLimit(dungeon, progress)) throw new BusinessException(429, "今日该单人秘境的挑战次数已用完");
        Boolean coolingDown = jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM solo_dungeon_logs WHERE player_id=? AND created_at>?)
                """, Boolean.class, id, Timestamp.from(now.minusSeconds(COOLDOWN_SECONDS)));
        if (Boolean.TRUE.equals(coolingDown)) throw new BusinessException(429, "请等待 3 秒再挑战或扫荡");

        int cost = dungeon.path("staminaCost").asInt();
        var recovered = stamina.recover(player.getStamina(), player.getMaxStamina(), player.getStaminaUpdatedAt(), now);
        if (recovered.stamina() < cost) throw new BusinessException(409, "精力不足");
        jdbc.update("UPDATE players SET stamina=?,stamina_updated_at=?,version=version+1 WHERE id=?",
                recovered.stamina() - cost, Timestamp.from(recovered.updatedAt()), id);

        JsonNode waves = dungeon.path("waves");
        var replays = new ArrayList<SoloDungeonWaveReplay>();
        int cleared = 0;
        int rounds = 0;
        if (sweep) {
            cleared = waves.size();
        } else {
            for (JsonNode wave : waves) {
                var replay = battles.againstMonster(player, monster(dungeon.path("boss"), wave),
                        dungeon.path("maxRoundsPerWave").asInt());
                boolean won = Integer.valueOf(1).equals(replay.winnerSide());
                replays.add(new SoloDungeonWaveReplay(wave.path("name").asText(), won, replay.rounds(), replay.battleLog()));
                rounds += replay.rounds();
                if (!won) break;
                cleared++;
            }
        }
        boolean victory = cleared == waves.size();
        boolean firstClear = victory && !progress.firstCleared();
        SoloDungeonReward rewards = NO_REWARD;
        if (victory) {
            rewards = grantRewards(view, player, dungeon, now);
            progress = progress.withClear(sweep, rounds);
            save(id, code, progress, now);
            if (firstClear) sendFirstClear(id, dungeon);
        }
        jdbc.update("""
                INSERT INTO solo_dungeon_logs(player_id,dungeon_code,victory,sweep,waves_cleared,rounds,reward_json,created_at)
                VALUES(?,?,?,?,?,?,CAST(? AS jsonb),?)
                """, id, code, victory, sweep, cleared, rounds, mapper.valueToTree(rewards).toString(), Timestamp.from(time.now()));
        return new SoloDungeonResult(code, victory, sweep, cleared, rounds, List.copyOf(replays), rewards, firstClear,
                describe(dungeon, progress, passOwned(id, passCode(dungeon))));
    }

    @Transactional
    public SoloDungeonProgress unlockExtra(String code) {
        PlayerEntity player = access.lockCurrent();
        access.requireNoBattle(player);
        JsonNode dungeon = requireUnlocked(data.readView(), player, code);
        long id = player.getId();
        Instant now = time.now();
        SavedProgress progress = progress(id, code, today(now));
        if (progress.dailyExtra() >= dungeon.path("dailyExtraLimit").asInt()) {
            throw new BusinessException(409, "今日该单人秘境的令牌加次已达上限");
        }
        String pass = passCode(dungeon);
        record Stack(long id, int quantity) {}
        List<Stack> stacks = jdbc.query("""
                SELECT id,quantity FROM player_items WHERE player_id=? AND item_code=? AND category='TOKEN'
                AND status='BAG' ORDER BY id LIMIT 1 FOR UPDATE
                """, (rs, row) -> new Stack(rs.getLong(1), rs.getInt(2)), id, pass);
        if (stacks.isEmpty()) throw new BusinessException(409, "储物袋中没有试炼令");
        Stack stack = stacks.getFirst();
        if (stack.quantity() == 1) jdbc.update("DELETE FROM player_items WHERE id=? AND player_id=?", stack.id(), id);
        else jdbc.update("UPDATE player_items SET quantity=quantity-1,updated_at=?,version=version+1 WHERE id=? AND player_id=?",
                Timestamp.from(now), stack.id(), id);
        progress = progress.withExtra();
        save(id, code, progress, now);
        audit(id, "SOLO_DUNGEON_PASS", 0, List.of(new SoloDungeonDrop(pass, -1)), now);
        return describe(dungeon, progress, passOwned(id, pass));
    }

    @Transactional(readOnly = true)
    public List<SoloDungeonLog> logs() {
        return jdbc.query("""
                SELECT id,dungeon_code,victory,sweep,waves_cleared,rounds,reward_json,created_at FROM solo_dungeon_logs
                WHERE player_id=? ORDER BY created_at DESC,id DESC LIMIT 20
                """, (rs, row) -> new SoloDungeonLog(rs.getLong(1), rs.getString(2), rs.getBoolean(3), rs.getBoolean(4), rs.getInt(5),
                rs.getInt(6), readReward(rs.getString(7)), rs.getTimestamp(8).toInstant()), access.currentId());
    }

    private static JsonNode requireUnlocked(ReadView view, PlayerEntity player, String code) {
        JsonNode dungeon = view.require("solo_dungeons", code);
        if (player.getRealmOrder() < dungeon.path("requiredRealmOrder").asInt()) {
            throw new BusinessException(409, "境界不足，尚未解锁此单人秘境");
        }
        return dungeon;
    }

    private SavedProgress progress(long id, String code, LocalDate today) {
        return jdbc.query("SELECT * FROM solo_dungeon_progress WHERE player_id=? AND dungeon_code=?",
                (rs, row) -> readProgress(rs).on(today), id, code).stream().findFirst().orElseGet(() -> SavedProgress.empty(today));
    }

    private static SavedProgress readProgress(ResultSet rs) throws SQLException {
        return new SavedProgress(rs.getBoolean("first_cleared"), rs.getObject("best_rounds", Integer.class),
                rs.getInt("total_clears"), rs.getInt("daily_attempts"), rs.getInt("daily_extra"), rs.getObject("attempt_date", LocalDate.class));
    }

    private void save(long id, String code, SavedProgress p, Instant now) {
        jdbc.update("""
                INSERT INTO solo_dungeon_progress(player_id,dungeon_code,first_cleared,best_rounds,total_clears,
                    daily_attempts,daily_extra,attempt_date,updated_at) VALUES(?,?,?,?,?,?,?,?,?)
                ON CONFLICT(player_id,dungeon_code) DO UPDATE SET first_cleared=excluded.first_cleared,
                    best_rounds=excluded.best_rounds,total_clears=excluded.total_clears,daily_attempts=excluded.daily_attempts,
                    daily_extra=excluded.daily_extra,attempt_date=excluded.attempt_date,updated_at=excluded.updated_at
                """, id, code, p.firstCleared(), p.bestRounds(), p.totalClears(), p.dailyAttempts(), p.dailyExtra(),
                p.attemptDate(), Timestamp.from(now));
    }

    private JsonNode monster(JsonNode boss, JsonNode wave) {
        var monster = mapper.createObjectNode().put("name", wave.path("name").asText())
                .put("title", boss.path("title").asText()).put("portrait", boss.path("portrait").asText());
        var stats = monster.putObject("baseStats");
        double scale = wave.path("scale").asDouble();
        for (String field : List.of("maxHp", "atk", "def", "spd")) {
            stats.put(field, (int) Math.clamp(Math.round(boss.path("baseStats").path(field).asInt() * scale), 1, Integer.MAX_VALUE));
        }
        return monster;
    }

    private SoloDungeonReward grantRewards(ReadView view, PlayerEntity player, JsonNode dungeon, Instant now) {
        JsonNode config = dungeon.path("rewards");
        var random = ThreadLocalRandom.current();
        long exp = inRange(config.path("expRange"), random);
        long stones = inRange(config.path("spiritStonesRange"), random);
        List<SoloDungeonDrop> items = new ArrayList<>();
        for (JsonNode drop : config.path("drops")) {
            if (random.nextDouble() >= drop.path("chance").asDouble()) continue;
            String code = drop.path("itemCode").asText();
            int quantity = (int) inRange(drop.path("quantityRange"), random);
            JsonNode item = view.require("items", code);
            grants.grant(player.getId(), code, quantity, now, item);
            items.add(new SoloDungeonDrop(code, quantity));
            if (drop.path("broadcast").asBoolean()) {
                announcements.announce("【单人秘境捷报】%s 于%s获得%s！".formatted(player.getDaoName(),
                        dungeon.path("name").asText(), item.path("name").asText()));
            }
        }
        jdbc.update("UPDATE players SET exp=exp+?,spirit_stones=spirit_stones+?,version=version+1 WHERE id=?",
                exp, stones, player.getId());
        audit(player.getId(), "SOLO_DUNGEON", stones, items, now);
        return new SoloDungeonReward(exp, stones, List.copyOf(items));
    }

    private void sendFirstClear(long playerId, JsonNode dungeon) {
        String name = dungeon.path("name").asText();
        JsonNode firstClear = dungeon.path("firstClearMail");
        List<StoredItem> items = new ArrayList<>();
        for (JsonNode item : firstClear.path("items")) {
            items.add(new StoredItem(item.path("itemCode").asText(), item.path("quantity").asInt(), mapper.createObjectNode()));
        }
        mail.send(playerId, MailService.Type.SYSTEM, name + "首通礼匣", "恭喜首次通关「" + name + "」。请领取飞书附件。",
                new MailService.Attachments(firstClear.path("spiritStones").asLong(), items));
    }

    private void audit(long id, String source, long stones, List<SoloDungeonDrop> items, Instant now) {
        jdbc.update("""
                INSERT INTO economy_logs(player_id,source_type,delta_stones,item_changes,created_at)
                VALUES(?,?,?,CAST(? AS jsonb),?)
                """, id, source, stones, mapper.valueToTree(items).toString(), Timestamp.from(now));
    }

    private SoloDungeonReward readReward(String json) {
        try {
            return mapper.readValue(json, SoloDungeonReward.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("单人秘境奖励记录无效", e);
        }
    }

    private long passOwned(long id, String code) {
        return jdbc.queryForObject("""
                SELECT COALESCE(SUM(quantity),0) FROM player_items WHERE player_id=? AND item_code=? AND category='TOKEN' AND status='BAG'
                """, Long.class, id, code);
    }

    private static int dailyLimit(JsonNode dungeon, SavedProgress p) {
        return dungeon.path("dailyFreeAttempts").asInt() + p.dailyExtra();
    }

    private static SoloDungeonProgress describe(JsonNode dungeon, SavedProgress p, long passOwned) {
        return new SoloDungeonProgress(p.firstCleared(), p.bestRounds(), p.totalClears(), p.dailyAttempts(), p.dailyExtra(),
                dailyLimit(dungeon, p), passOwned);
    }

    private static LocalDate today(Instant now) { return now.atZone(ZONE).toLocalDate(); }
    private static String passCode(JsonNode dungeon) { return dungeon.path("extraPassItemCode").asText(); }

    private static long inRange(JsonNode range, ThreadLocalRandom random) {
        long min = range.get(0).asLong(), max = range.get(1).asLong();
        if (min == max) return min;
        return max < Long.MAX_VALUE ? random.nextLong(min, max + 1)
                : min == 0 ? random.nextLong() & Long.MAX_VALUE : random.nextLong(min - 1, max) + 1;
    }
}
