package com.wangchen.raid;

import static com.wangchen.raid.SecretRaidSession.*;
import static com.wangchen.team.TeamRoster.check;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.*;
import com.wangchen.chat.SystemMessageService;
import com.wangchen.common.*;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.idle.StaminaSettings;
import com.wangchen.item.ItemGrantService;
import com.wangchen.player.*;
import com.wangchen.team.TeamRoster;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.util.*;

@Service
public class SecretRaidManager {
    private final JdbcTemplate db;
    private final PlayerAccess access;
    private final GameDataRegistry data;
    private final TimeProvider time;
    private final TeamRoster roster;
    private final ItemGrantService grants;
    private final StaminaSettings stamina;
    private final ObjectMapper mapper;
    private final SecretRaidEngine engine;
    private final SystemMessageService messages;

    public SecretRaidManager(
            JdbcTemplate db,
            PlayerAccess access,
            GameDataRegistry data,
            TimeProvider time,
            TeamRoster roster,
            ItemGrantService grants,
            StaminaSettings stamina,
            ObjectMapper mapper,
            SecretRaidEngine engine,
            SystemMessageService messages) {
        this.messages = messages;
        this.db = db;
        this.access = access;
        this.data = data;
        this.time = time;
        this.roster = roster;
        this.grants = grants;
        this.stamina = stamina;
        this.mapper = mapper;
        this.engine = engine;
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private SecretRaidSession parse(String value) {
        try {
            return mapper.readValue(value, SecretRaidSession.class);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Transactional
    public Snapshot start() {
        long me = access.currentId();
        var team = roster.open(roster.required(me));
        team.requireLeader(me);
        check(
                team.members().size() >= 2
                        && team.members().stream().allMatch(TeamRoster.Member::ready),
                "至少两位道友全员准备后方可远征");
        var view = data.readView();
        var region = view.require("regions", team.regionCode());
        var s = new SecretRaidSession();
        s.raidId = UUID.randomUUID().toString();
        s.teamId = team.teamId();
        s.teamTitle = team.title();
        s.regionCode = team.regionCode();
        s.background = region.path("background").asText();
        s.regionName = region.path("name").asText();
        var now = time.now();
        // No caller/leader row lock before this loop. Always lock every player in ascending
        // player_id order.
        for (long id : team.ids()) {
            var p = access.lockPlayer(id);
            access.requireNoBattle(p);
            check(
                    p.getRealmOrder() >= region.path("requiredRealmOrder").asInt(),
                    p.getDaoName() + "境界不足");
            check(
                    db.queryForObject(
                                    "SELECT status FROM users WHERE id=?",
                                    Integer.class,
                                    p.getUserId())
                            == 1,
                    "队员账号不可用");
            if (Vitals.settle(db, id, now)) p = access.lockPlayer(id);
            check(p.getHp() > 0, p.getDaoName() + "需要疗伤");
            var recovered =
                    stamina.recover(
                            p.getStamina(), p.getMaxStamina(), p.getStaminaUpdatedAt(), now);
            check(recovered.stamina() >= 5, p.getDaoName() + "精力不足");
            db.update(
                    """
UPDATE players SET stamina=?,stamina_updated_at=?,flags=jsonb_set(flags,'{activeRaidId}',to_jsonb(?::text)),
    version=version+1 WHERE id=?
""",
                    recovered.stamina() - 5,
                    Timestamp.from(recovered.updatedAt()),
                    s.raidId,
                    id);
            s.members.add(fighter(p, view));
        }
        roster.consume(team.keyBearerPlayerId(), TeamRoster.key(region));
        for (var owner : s.members) {
            for (var code :
                    db.queryForList(
                            "SELECT item_code FROM player_items WHERE player_id=? AND"
                                + " status='EQUIPPED'",
                            String.class,
                            owner.playerId)) {
                var item = view.require("items", code);
                var e = item.path("specialEffects");
                owner.raidDamageBonus += e.path("raidDamageBonus").asDouble();
                owner.thunderReduction += e.path("thunderReduction").asDouble();
                double shield =
                        e.path("teamStartShield")
                                .asDouble(e.path("battleStartShieldMaxHpRatio").asDouble());
                if (shield > 0)
                    for (var ally : e.has("teamStartShield") ? s.members : List.of(owner))
                        SecretRaidEngine.buff(
                                owner, ally, item.path("name").asText(), 1, shield, 0);
            }
        }
        for (var boss : view.collection("bosses"))
            if (team.regionCode().equals(boss.path("regionCode").asText())) {
                engine.begin(s, boss, time.now().toEpochMilli());
                for (var drop : boss.at("/rewards/drops")) {
                    String code = drop.path("itemCode").asText();
                    s.loot.put(code, view.require("items", code));
                }
            }
        check(s.boss.config != null, "秘境首领未配置");
        persist(s);
        roster.publish(s.teamId);
        return s.snapshot(me, time.now().toEpochMilli());
    }

    private Fighter fighter(PlayerEntity p, GameDataRegistry.ReadView view) {
        var f = new Fighter();
        f.playerId = p.getId();
        f.daoName = p.getDaoName();
        f.avatarCode = p.getAvatarCode();
        f.spiritRoot = p.getSpiritRoot();
        f.realmName = view.require("realms", p.getRealmCode()).path("name").asText();
        f.hp = p.getHp();
        f.maxHp = p.getMaxHp();
        f.mp = p.getMp();
        f.maxMp = p.getMaxMp();
        f.atk = p.getAtk();
        f.def = p.getDef();
        f.spd = p.getSpd();
        f.skills =
                db.query(
                        "SELECT skill_code,level,combat_slot FROM player_skills WHERE player_id=?"
                            + " AND combat_slot IS NOT NULL ORDER BY combat_slot",
                        (r, k) -> {
                            var v = new Slot();
                            var config =
                                    (com.fasterxml.jackson.databind.node.ObjectNode)
                                            view.require("skills", r.getString(1));
                            v.config = config.put("slot", r.getInt(3));
                            v.level = r.getInt(2);
                            return v;
                        },
                        p.getId());
        db.query(
                "SELECT item_code,sum(quantity) FROM player_items WHERE player_id=? AND"
                    + " status='BAG' GROUP BY item_code ORDER BY item_code",
                r -> {
                    var cfg = view.require("items", r.getString(1));
                    if ((cfg.path("usableInBattle").asBoolean()
                                    || cfg.path("usableInRaid").asBoolean())
                            && p.getRealmOrder() >= cfg.path("requiredRealmOrder").asInt(1)) {
                        var v = new Slot();
                        v.config = cfg;
                        v.quantity = r.getInt(2);
                        f.items.add(v);
                    }
                },
                p.getId());
        return f;
    }

    public Snapshot current(long player) {
        var rows =
                db.queryForList(
                        """
SELECT t.raid_state::text FROM secret_team_members m JOIN secret_teams t ON m.team_id=t.id
WHERE player_id=? AND t.status='IN_RAID'
""",
                        String.class,
                        player);
        return rows.isEmpty()
                ? null
                : parse(rows.getFirst()).snapshot(player, time.now().toEpochMilli());
    }

    private SecretRaidSession lock(long teamId) {
        var rows =
                db.queryForList(
                        "SELECT raid_state::text FROM secret_teams WHERE id=? AND status='IN_RAID'"
                            + " FOR UPDATE",
                        String.class,
                        teamId);
        return rows.isEmpty() ? null : parse(rows.getFirst());
    }

    @Transactional
    public void action(long player, JsonNode cmd) {
        var s = lock(roster.required(player));
        check(s != null && s.raidId.equals(cmd.path("raidId").textValue()), "战局已变化");
        var expected = cmd.path("expectedRound");
        check(
                expected.isIntegralNumber()
                        && expected.canConvertToInt()
                        && s.round == expected.intValue(),
                "回合已变化，请重新下令");
        var target = cmd.path("targetPlayerId");
        check(
                !cmd.hasNonNull("targetPlayerId")
                        || (target.isIntegralNumber() && target.canConvertToLong()),
                "无效指定目标");
        var a =
                new Action(
                        cmd.path("actionType").asText(),
                        cmd.path("skillCode").textValue(),
                        cmd.path("itemCode").textValue(),
                        target.isIntegralNumber() ? target.longValue() : null);
        engine.submit(s, player, a, time.now().toEpochMilli());
        if ("ITEM".equals(a.actionType())) {
            // A terminal item command must not acquire the sender before lower-id teammates.
            if ("ACTIVE".equals(s.status)) access.lockPlayer(player);
            else s.members.forEach(f -> access.lockPlayer(f.playerId));
            roster.consume(player, a.itemCode());
        }
        persist(s);
    }

    @Transactional
    public void expire(long teamId) {
        var s = lock(teamId);
        long now = time.now().toEpochMilli();
        if (s == null || now < s.roundDeadlineAt) return;
        engine.timeout(s, now);
        persist(s);
    }

    private void persist(SecretRaidSession s) {
        if ("ACTIVE".equals(s.status)) {
            db.update(
                    "UPDATE secret_teams SET"
                        + " status='IN_RAID',active_raid_id=?,raid_state=?::jsonb,updated_at=now()"
                        + " WHERE id=?",
                    s.raidId,
                    json(s),
                    s.teamId);
        } else settle(s);
        for (var f : s.members)
            roster.send(
                    f.playerId, "RAID_UPDATE", s.snapshot(f.playerId, time.now().toEpochMilli()));
    }

    private void settle(SecretRaidSession s) {
        var now = time.now();
        var cfg = s.boss.config;
        boolean won = "VICTORY".equals(s.status);
        db.update(
                """
INSERT INTO secret_raid_logs(raid_id,region_code,boss_code,boss_name,outcome,rounds,team_size,mvp_dao_name,summary_json,finished_at)
VALUES (?,?,?,?,?,?,?,?,?::jsonb,?)
""",
                s.raidId,
                s.regionCode,
                cfg.path("code").asText(),
                cfg.path("name").asText(),
                s.status,
                s.round,
                s.members.size(),
                won ? s.scores.getFirst().daoName() : null,
                json(Map.of("teamTitle", s.teamTitle, "ranking", s.scores, "rewards", s.rewards)),
                Timestamp.from(now));
        Set<String> announced = new HashSet<>();
        for (var row : cfg.at("/rewards/drops"))
            if (row.path("broadcast").asBoolean()) announced.add(row.path("itemCode").asText());
        for (var f : s.members) {
            access.lockPlayer(f.playerId);
            var reward = s.rewards.getOrDefault(f.playerId, new Reward(0, 0, List.of()));
            check(
                    db.update(
                                    """
UPDATE players SET flags=flags-'activeRaidId',hp=?,mp=?,exp=exp+?,spirit_stones=spirit_stones+?,
    vitals_updated_at=?,version=version+1 WHERE id=? AND flags->>'activeRaidId'=?
""",
                                    f.hp,
                                    f.mp,
                                    reward.exp(),
                                    reward.spiritStones(),
                                    Timestamp.from(now),
                                    f.playerId,
                                    s.raidId)
                            == 1,
                    "战局状态不符");
            if (!won) continue;
            for (var drop : reward.drops()) {
                var item = s.loot.get(drop.itemCode());
                grants.grant(f.playerId, drop.itemCode(), drop.quantity(), now, item);
                if (announced.contains(drop.itemCode())) {
                    messages.announce(f.daoName + "击败【" + cfg.path("name").asText()
                            + "】，获得稀有掉落【" + item.path("name").asText() + "】×" + drop.quantity() + "！");
                }
            }
            db.update(
                    """
INSERT INTO player_region_progress(player_id,region_code,secret_unlocked,unlocked_at) VALUES (?,?,true,?)
ON CONFLICT (player_id,region_code) DO UPDATE SET secret_unlocked=true,
    unlocked_at=coalesce(player_region_progress.unlocked_at,excluded.unlocked_at),updated_at=now()
""",
                    f.playerId,
                    s.regionCode,
                    Timestamp.from(now));
        }
        db.update(
                "UPDATE secret_teams SET status='OPEN',active_raid_id=NULL,raid_state=NULL WHERE"
                    + " id=?",
                s.teamId);
        db.update("UPDATE secret_team_members SET ready=false WHERE team_id=?", s.teamId);
        roster.publish(s.teamId);
    }
}
