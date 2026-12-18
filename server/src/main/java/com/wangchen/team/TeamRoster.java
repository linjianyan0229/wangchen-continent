package com.wangchen.team;

import com.fasterxml.jackson.databind.JsonNode;
import com.wangchen.battle.ws.CommunitySocketHandler;
import com.wangchen.battle.ws.WsEnvelope;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.idle.StaminaSettings;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;

@Component
public class TeamRoster {
    private final JdbcTemplate db;
    private final GameDataRegistry data;
    private final StaminaSettings stamina;
    private final TimeProvider time;
    private final ApplicationEventPublisher events;
    private final CommunitySocketHandler sockets;

    public TeamRoster(
            JdbcTemplate db,
            GameDataRegistry data,
            StaminaSettings stamina,
            TimeProvider time,
            ApplicationEventPublisher events,
            CommunitySocketHandler sockets) {
        this.db = db;
        this.data = data;
        this.stamina = stamina;
        this.time = time;
        this.events = events;
        this.sockets = sockets;
    }

    public record Member(
            long playerId,
            String daoName,
            String realmName,
            int realmOrder,
            String spiritRoot,
            String avatarCode,
            int hp,
            int maxHp,
            int atk,
            int stamina,
            int keyCount,
            boolean ready,
            boolean busy) {}

    public record TeamSnapshot(
            long teamId,
            String teamCode,
            String regionCode,
            String title,
            String status,
            int maxMembers,
            boolean requiresPasscode,
            long leaderPlayerId,
            long keyBearerPlayerId,
            List<Member> members,
            boolean full,
            String activeRaidId) {
        public List<Long> ids() {
            return members.stream().map(Member::playerId).sorted().toList();
        }

        public void requireLeader(long id) {
            check(leaderPlayerId == id, "仅队长可操作");
        }
    }

    public record Delivery(long playerId, WsEnvelope frame) {}

    public void send(long player, String type, Object payload) {
        events.publishEvent(new Delivery(player, WsEnvelope.of(type, null, payload)));
    }

    @TransactionalEventListener
    public void deliver(Delivery event) {
        sockets.sendTo(event.playerId(), event.frame());
    }

    public static void check(boolean ok, String message) {
        if (!ok) throw new BusinessException(409, message);
    }

    public Long teamOf(long player) {
        return db.queryForObject(
                "SELECT max(team_id) FROM secret_team_members WHERE player_id=?",
                Long.class,
                player);
    }

    public long required(long player) {
        Long team = teamOf(player);
        check(team != null, "尚未加入秘境队伍");
        return team;
    }

    public JsonNode region(String code) {
        if (code == null) throw new BusinessException(400, "请选择秘境");
        var region = data.require("regions", code);
        check("SECRET_REALM".equals(region.path("type").asText()), "请选择秘境");
        return region;
    }

    public static String key(JsonNode region) {
        return region.at("/teamUnlockRule/keyItemCode").asText();
    }

    public int quantity(long player, String code) {
        return db.queryForObject(
                "SELECT coalesce(sum(quantity),0) FROM player_items WHERE player_id=? AND"
                    + " item_code=? AND status='BAG'",
                Integer.class,
                player,
                code);
    }

    /** Caller already owns the player row. Only a BAG stack can be spent. */
    public void consume(long player, String code) {
        var stacks =
                db.queryForList(
                        "SELECT id,quantity FROM player_items WHERE player_id=? AND item_code=? AND"
                            + " status='BAG' ORDER BY id LIMIT 1 FOR UPDATE",
                        player,
                        code);
        check(!stacks.isEmpty(), "储物袋中缺少" + data.require("items", code).path("name").asText());
        var stack = stacks.getFirst();
        if (((Number) stack.get("quantity")).intValue() == 1)
            db.update("DELETE FROM player_items WHERE id=?", stack.get("id"));
        else
            db.update(
                    "UPDATE player_items SET quantity=quantity-1,version=version+1,updated_at=now()"
                        + " WHERE id=?",
                    stack.get("id"));
    }

    public TeamSnapshot snapshot(long id, boolean lock) {
        var teams =
                db.query(
                        "SELECT * FROM secret_teams WHERE id=? AND status<>'DISBANDED'"
                                + (lock ? " FOR UPDATE" : ""),
                        (rs, row) -> {
                            String code = rs.getString("region_code");
                            int max = rs.getInt("max_members");
                            var members = members(id, key(region(code)));
                            return new TeamSnapshot(
                                    id,
                                    rs.getString("team_code"),
                                    code,
                                    rs.getString("title"),
                                    rs.getString("status"),
                                    max,
                                    rs.getString("passcode") != null,
                                    rs.getLong("leader_player_id"),
                                    rs.getLong("key_bearer_player_id"),
                                    members,
                                    members.size() >= max,
                                    rs.getString("active_raid_id"));
                        },
                        id);
        check(!teams.isEmpty(), "队伍不存在或已解散");
        return teams.getFirst();
    }

    private List<Member> members(long id, String key) {
        return db.query(
                """
SELECT p.*,m.ready, (SELECT coalesce(sum(quantity),0) FROM player_items
    WHERE player_id=p.id AND status='BAG' AND item_code=?) AS keys,
    jsonb_exists_any(p.flags, ARRAY['activeBattleId','activeRaidId','activeTribulationId']) AS busy
FROM secret_team_members m JOIN players p ON p.id=m.player_id
WHERE m.team_id=? ORDER BY m.joined_at,m.player_id
""",
                (p, row) ->
                        new Member(
                                p.getLong("id"),
                                p.getString("dao_name"),
                                data.require("realms", p.getString("realm_code"))
                                        .path("name")
                                        .asText(),
                                p.getInt("realm_order"),
                                p.getString("spirit_root"),
                                p.getString("avatar_code"),
                                p.getInt("hp"),
                                p.getInt("max_hp"),
                                p.getInt("atk"),
                                stamina.recover(
                                                p.getInt("stamina"),
                                                p.getInt("max_stamina"),
                                                p.getTimestamp("stamina_updated_at").toInstant(),
                                                time.now())
                                        .stamina(),
                                p.getInt("keys"),
                                p.getBoolean("ready"),
                                p.getBoolean("busy")),
                key,
                id);
    }

    public TeamSnapshot open(long id) {
        var team = snapshot(id, true);
        check("OPEN".equals(team.status()), "远征已开始，无法变更队伍");
        return team;
    }

    public TeamSnapshot publish(long id) {
        db.update("UPDATE secret_teams SET updated_at=now() WHERE id=?", id);
        var team = snapshot(id, false);
        team.ids().forEach(player -> send(player, "TEAM_UPDATE", team));
        return team;
    }
}
