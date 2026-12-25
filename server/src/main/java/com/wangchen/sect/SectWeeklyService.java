package com.wangchen.sect;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.item.ItemGrantService;
import com.wangchen.item.EquipmentAffixGenerator;
import com.wangchen.item.ItemGrantService.StoredItem;
import com.wangchen.mail.MailService;
import com.wangchen.player.PlayerAccess;
import com.wangchen.sect.SectBossBattle.Beast;
import com.wangchen.sect.SectBossBattle.BossRound;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAdjusters;
import java.util.*;

@Service
@Transactional
public class SectWeeklyService {
    record Period(LocalDate day, String week, Instant resetsAt) {
        static Period at(Instant now) {
            var d = now.atZone(SectQueries.SHANGHAI).toLocalDate();
            String week =
                    String.format(
                            Locale.ROOT,
                            "%04d-W%02d",
                            d.get(IsoFields.WEEK_BASED_YEAR),
                            d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
            return new Period(
                    d,
                    week,
                    d.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                            .atStartOfDay(SectQueries.SHANGHAI)
                            .toInstant());
        }
    }

    public record Goods(
            String code,
            String name,
            String itemCode,
            int quantity,
            int contributionCost,
            int requiredVein,
            int weeklyLimit) {
        void check(int level, int bought, long balance) {
            if (level < requiredVein)
                throw new BusinessException(403, "宗门灵脉尚未达到 " + requiredVein + " 级");
            if (bought >= weeklyLimit) throw new BusinessException(409, "本周已达兑换上限");
            if (balance < contributionCost) throw new BusinessException(409, "可用贡献不足");
        }
    }

    public record SectShop(
            String weekKey,
            Instant resetsAt,
            long contribution,
            List<Goods> goods,
            Map<String, Integer> purchased) {}

    public record DamageRank(long playerId, String daoName, long damage) {}

    public record WeeklyBoss(
            String weekKey,
            Instant resetsAt,
            String bossCode,
            String name,
            int maxHp,
            int currentHp,
            int atk,
            int def,
            int attemptsLeft,
            int spiritStones,
            int exp,
            List<DamageRank> ranking,
            List<BossRound> battleLog,
            int lastDamage) {}

    private record Membership(long playerId, long sectId, int vein, long balance) {}

    record Instance(long id, Beast beast, int hp) {}

    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final GameDataRegistry data;
    private final PlayerAccess access;
    private final TimeProvider time;
    private final ItemGrantService grants;
    private final SectSupport support;
    private final SectBossBattle engine;
    private final MailService mail;
    private final List<Goods> goods;

    public SectWeeklyService(
            JdbcTemplate db,
            ObjectMapper json,
            GameDataRegistry data,
            PlayerAccess access,
            TimeProvider time,
            ItemGrantService grants,
            SectSupport support,
            SectBossBattle engine,
            MailService mail)
            throws IOException {
        this.db = db;
        this.json = json;
        this.data = data;
        this.access = access;
        this.time = time;
        this.grants = grants;
        this.support = support;
        this.engine = engine;
        this.mail = mail;
        try (var in = new ClassPathResource("game-data/sect_shop.json").getInputStream()) {
            goods = List.of(json.readValue(in, Goods[].class));
        }
        var codes = new HashSet<String>();
        for (var g : goods) {
            data.require("items", g.itemCode());
            if (g.quantity() < 1
                    || g.contributionCost() < 1
                    || g.weeklyLimit() < 1
                    || g.requiredVein() < 1
                    || g.requiredVein() > 5
                    || !codes.add(g.code())) throw new IllegalStateException("藏宝阁配置无效");
        }
    }

    // Acquire the sect before reading balances, including when another strike just paid a dividend.
    private Membership membership(long player) {
        var sect =
                db.queryForList(
                        """
SELECT s.id FROM sects s JOIN sect_members m ON m.sect_id=s.id WHERE m.player_id=? FOR UPDATE OF s
""",
                        Long.class,
                        player);
        if (sect.isEmpty()) throw new BusinessException(409, "请先加入宗门");
        return db.queryForObject(
                """
SELECT s.spirit_vein_level,m.contribution FROM sects s JOIN sect_members m ON m.sect_id=s.id
WHERE m.player_id=? AND s.id=? FOR UPDATE OF m
""",
                (r, n) -> new Membership(player, sect.getFirst(), r.getInt(1), r.getLong(2)),
                player,
                sect.getFirst());
    }

    public SectShop shop() {
        var m = membership(access.lockPlayer(access.currentId()).getId());
        return offers(m, Period.at(time.now()));
    }

    private SectShop offers(Membership m, Period period) {
        Map<String, Integer> counts = new HashMap<>();
        db.query(
                "SELECT goods_code,bought_count FROM sect_shop_purchases WHERE player_id=? AND"
                    + " week_key=?",
                rs -> {
                    counts.put(rs.getString(1), rs.getInt(2));
                },
                m.playerId(),
                period.week());
        return new SectShop(period.week(), period.resetsAt(), m.balance(), goods, counts);
    }

    public SectShop buy(String code) {
        var player = access.lockPlayer(access.currentId());
        access.requireNoBattle(player);
        var m = membership(player.getId());
        Instant now = time.now();
        var period = Period.at(now);
        var g =
                goods.stream()
                        .filter(x -> x.code().equals(code))
                        .findFirst()
                        .orElseThrow(() -> new BusinessException(400, "请选择有效藏品"));
        var shop = offers(m, period);
        g.check(m.vein(), shop.purchased().getOrDefault(code, 0), m.balance());
        int changed =
                db.update(
                        """
INSERT INTO sect_shop_purchases(sect_id,player_id,week_key,goods_code,bought_count,updated_at) VALUES(?,?,?,?,1,?)
ON CONFLICT(player_id,week_key,goods_code) DO UPDATE SET bought_count=sect_shop_purchases.bought_count+1,
    sect_id=excluded.sect_id,updated_at=excluded.updated_at WHERE sect_shop_purchases.bought_count < ?
""",
                        m.sectId(),
                        m.playerId(),
                        period.week(),
                        code,
                        Timestamp.from(now),
                        g.weeklyLimit());
        if (changed != 1) throw new BusinessException(409, "本周已达兑换上限");
        db.update(
                "UPDATE sect_members SET contribution=contribution-? WHERE player_id=?",
                g.contributionCost(),
                m.playerId());
        grants.grant(m.playerId(), g.itemCode(), g.quantity(), now);
        audit(
                m,
                "SECT_SHOP",
                0,
                Map.of(
                        "itemCode",
                        g.itemCode(),
                        "quantity",
                        g.quantity(),
                        "contribution",
                        -g.contributionCost()),
                now);
        support.changed(m.sectId(), "SHOP");
        return offers(
                new Membership(
                        m.playerId(), m.sectId(), m.vein(), m.balance() - g.contributionCost()),
                period);
    }

    private Instance instance(Membership m, Period period) {
        var b = Beast.tier(m.vein());
        db.update(
                """
INSERT INTO sect_weekly_bosses(sect_id,week_key,boss_code,boss_name,max_hp,current_hp) VALUES(?,?,?,?,?,?)
ON CONFLICT (sect_id,week_key) DO NOTHING
""",
                m.sectId(),
                period.week(),
                b.code,
                b.title,
                b.hp,
                b.hp);
        return db.queryForObject(
                "SELECT id,boss_code,current_hp FROM sect_weekly_bosses WHERE sect_id=? AND"
                    + " week_key=? FOR UPDATE",
                (r, n) -> new Instance(r.getLong(1), Beast.from(r.getString(2)), r.getInt(3)),
                m.sectId(),
                period.week());
    }

    private List<DamageRank> ranks(long id) {
        return db.query(
                """
SELECT p.id, p.dao_name, sum(a.damage) AS damage FROM sect_boss_attempts a
JOIN players p ON p.id=a.player_id JOIN sect_members m ON m.player_id=p.id AND m.sect_id=a.sect_id
WHERE weekly_boss_id=? GROUP BY p.id HAVING sum(a.damage)>0 ORDER BY sum(a.damage) DESC,min(a.id)
""",
                (r, n) -> new DamageRank(r.getLong(1), r.getString(2), r.getLong(3)),
                id);
    }

    public WeeklyBoss boss() {
        return resolve(false);
    }

    public WeeklyBoss attack() {
        return resolve(true);
    }

    static void canAttack(int used, int hp) {
        if (hp <= 0) throw new BusinessException(409, "本周妖兽已经伏诛");
        if (used >= 2) throw new BusinessException(409, "今日两次出剑机会已用尽");
    }

    private WeeklyBoss resolve(boolean strike) {
        var p = access.lockPlayer(access.currentId());
        if (strike) access.requireNoBattle(p);
        var m = membership(p.getId());
        Instant now = time.now();
        var period = Period.at(now);
        var instance = instance(m, period);
        var b = instance.beast();
        int hp = instance.hp();
        int used =
                db.queryForObject(
                        "SELECT count(*) FROM sect_boss_attempts WHERE player_id=? AND"
                            + " attempt_date=?",
                        Integer.class,
                        p.getId(),
                        period.day());
        List<BossRound> log;
        if (strike) {
            canAttack(used, hp);
            var view = data.readView();
            var skills =
                    db.query(
                            "SELECT skill_code,level FROM player_skills WHERE player_id=? AND"
                                + " combat_slot IS NOT NULL ORDER BY combat_slot",
                            (r, n) ->
                                    ((ObjectNode) view.require("skills", r.getString(1)))
                                            .put("level", r.getInt(2)),
                            p.getId());
            log = engine.fight(p, b, hp, skills);
            int damage = log.stream().mapToInt(BossRound::damage).sum();
            hp -= damage;
            db.update(
                    """
INSERT INTO sect_boss_attempts(weekly_boss_id,sect_id,player_id,attempt_date,damage,battle_log,created_at)
VALUES(?,?,?,?,?,CAST(? AS jsonb),?)
""",
                    instance.id(),
                    m.sectId(),
                    p.getId(),
                    period.day(),
                    damage,
                    json.valueToTree(log).toString(),
                    Timestamp.from(now));
            used++;
            db.update(
                    "UPDATE sect_weekly_bosses SET current_hp=?,defeated_at=? WHERE id=?",
                    hp,
                    hp == 0 ? Timestamp.from(now) : null,
                    instance.id());
            db.update(
                    "UPDATE players SET spirit_stones=spirit_stones+?,exp=exp+?,version=version+1"
                        + " WHERE id=?",
                    b.stones,
                    b.exp,
                    p.getId());
            credit(m.sectId(), p.getId(), 30);
            audit(
                    m,
                    "SECT_BOSS",
                    b.stones,
                    Map.of(
                            "bossId",
                            instance.id(),
                            "damage",
                            damage,
                            "exp",
                            b.exp,
                            "contribution",
                            30),
                    now);
            if (hp == 0) distribute(m.sectId(), instance);
            support.changed(m.sectId(), "WEEKLY_BOSS");
        } else {
            var rows =
                    db.queryForList(
                            "SELECT battle_log FROM sect_boss_attempts WHERE weekly_boss_id=? AND"
                                + " player_id=? ORDER BY id DESC LIMIT 1",
                            String.class,
                            instance.id(),
                            p.getId());
            try {
                log =
                        rows.isEmpty()
                                ? List.of()
                                : List.of(json.readValue(rows.getFirst(), BossRound[].class));
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("战报异常", e);
            }
        }
        return new WeeklyBoss(
                period.week(),
                period.resetsAt(),
                b.code,
                b.title,
                b.hp,
                hp,
                b.atk,
                b.def,
                Math.max(0, 2 - used),
                b.stones,
                b.exp,
                ranks(instance.id()).stream().limit(10).toList(),
                log,
                log.stream().mapToInt(BossRound::damage).sum());
    }

    private void credit(long sectId, long playerId, int amount) {
        db.update(
                "UPDATE sect_members SET contribution=contribution+?,"
                    + " lifetime_contribution=lifetime_contribution+? WHERE sect_id=? AND"
                    + " player_id=?",
                amount,
                amount,
                sectId,
                playerId);
    }

    void distribute(long sect, Instance instance) {
        if (db.update(
                        "UPDATE sect_weekly_bosses SET reward_distributed=true WHERE id=? AND"
                            + " current_hp=0 AND NOT reward_distributed",
                        instance.id())
                != 1) return;
        var b = instance.beast();
        db.update("UPDATE sects SET funds=funds+300,version=version+1 WHERE id=?", sect);
        int rank = 0;
        for (var row : ranks(instance.id())) {
            rank++;
            credit(sect, row.playerId(), 120);
            mail.send(
                    row.playerId(),
                    MailService.Type.SECT_NOTICE,
                    "破魔分红 · " + b.title,
                    "同门齐心，镇宗妖兽已伏诛。120 贡献已入账，请查收灵石与洗练灵石。",
                    new MailService.Attachments(b.dividend, List.of(item("mat_reforge_stone", 2))));
            if (rank <= 3)
                mail.send(
                        row.playerId(),
                        MailService.Type.SECT_NOTICE,
                        "镇宗战功 · 第" + rank + "名",
                        "本周累计造成 " + row.damage() + " 点伤害，请查收额外嘉奖。",
                        new MailService.Attachments(0, rankRewards(b, rank, java.util.concurrent.ThreadLocalRandom.current().nextDouble())));
        }
        support.announce(sect, "【镇宗捷报】同门齐心诛灭本周镇宗魔兽【" + b.title + "】，破魔分红已飞书送达！");
    }

    List<StoredItem> rankRewards(Beast beast, int rank, double roll) {
        if (rank != 1) return List.of(item("mat_reforge_stone", 1));
        var rewards = new ArrayList<>(List.of(item(beast.prize, 3), item("mat_reforge_stone", 2)));
        // Only the weekly damage leader enters the star beast's equipment pool.
        if (beast == Beast.STAR_BEAST && roll < .05) {
            String code = "equip_immortal_aegis";
            var extra = new EquipmentAffixGenerator(json).initialize(data.require("items", code), null);
            rewards.add(new StoredItem(code, 1, extra));
        }
        return rewards;
    }

    private StoredItem item(String code, int count) {
        return new StoredItem(code, count, json.createObjectNode());
    }

    private void audit(
            Membership m, String source, int stones, Map<String, Object> action, Instant now) {
        var detail = json.valueToTree(List.of(action));
        ((ObjectNode) detail.get(0)).put("sectId", m.sectId());
        db.update(
                "INSERT INTO"
                    + " economy_logs(player_id,source_type,delta_stones,item_changes,created_at)"
                    + " VALUES(?,?,?,CAST(? AS jsonb),?)",
                m.playerId(),
                source,
                stones,
                detail.toString(),
                Timestamp.from(now));
    }
}
