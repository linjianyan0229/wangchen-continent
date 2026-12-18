package com.wangchen.team;

import static com.wangchen.team.TeamRoster.*;

import com.wangchen.battle.ws.CommunitySocketHandler;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.moderation.ContentModerationService;
import com.wangchen.moderation.ModerationScene;
import com.wangchen.player.PlayerAccess;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.util.*;

@Service
@Transactional
public class TeamService {
    private final JdbcTemplate db;
    private final TeamRoster roster;
    private final PlayerAccess access;
    private final TimeProvider time;
    private final GameDataRegistry data;
    private final ContentModerationService moderation;
    private final CommunitySocketHandler sockets;
    private final SecureRandom random = new SecureRandom();

    public TeamService(
            JdbcTemplate db,
            TeamRoster roster,
            PlayerAccess access,
            TimeProvider time,
            GameDataRegistry data,
            ContentModerationService moderation,
            CommunitySocketHandler sockets) {
        this.db = db;
        this.roster = roster;
        this.access = access;
        this.time = time;
        this.data = data;
        this.moderation = moderation;
        this.sockets = sockets;
    }

    public record Invite(
            long inviteId,
            String teamCode,
            String regionCode,
            String regionName,
            String leaderName,
            String leaderRealm,
            String title,
            long expiresAt) {}

    public record Progress(String regionCode, int keyCount, boolean cleared) {}

    public record Lobby(
            List<TeamSnapshot> teams,
            TeamSnapshot myTeam,
            List<Invite> pendingInvites,
            List<Progress> progress) {}

    public record Create(String regionCode, String title, int maxMembers, String passcode) {}

    public record Join(Long teamId, String teamCode, String passcode) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Lobby lobby(String filter) {
        long me = access.currentId();
        Long mine = roster.teamOf(me);
        var teams =
                db
                        .queryForList(
                                "SELECT id FROM secret_teams WHERE status='OPEN' AND (?='' OR"
                                    + " region_code=?) ORDER BY created_at DESC",
                                Long.class,
                                Objects.requireNonNullElse(filter, ""),
                                filter)
                        .stream()
                        .map(id -> roster.snapshot(id, false))
                        .toList();
        var cleared =
                db.queryForList(
                        "SELECT region_code FROM player_region_progress WHERE player_id=? AND"
                            + " secret_unlocked",
                        String.class,
                        me);
        var progress = new ArrayList<Progress>();
        for (var r : data.readView().collection("regions")) {
            if (!"SECRET_REALM".equals(r.path("type").asText())) continue;
            String code = r.path("code").asText();
            progress.add(new Progress(code, roster.quantity(me, key(r)), cleared.contains(code)));
        }
        return new Lobby(
                teams, mine == null ? null : roster.snapshot(mine, false), pending(me), progress);
    }

    private List<Invite> pending(long player) {
        return db.query(
                """
SELECT i.id,t.team_code,t.region_code,p.dao_name,p.realm_code,t.title,i.expires_at
FROM secret_team_invites i JOIN secret_teams t ON t.id=i.team_id JOIN players p ON t.leader_player_id=p.id
WHERE i.status='PENDING' AND i.to_player_id=? AND i.expires_at>? AND t.status='OPEN' ORDER BY i.id DESC
""",
                (r, k) ->
                        new Invite(
                                r.getLong(1),
                                r.getString(2),
                                r.getString(3),
                                roster.region(r.getString(3)).path("name").asText(),
                                r.getString(4),
                                data.require("realms", r.getString(5)).path("name").asText(),
                                r.getString(6),
                                r.getTimestamp(7).getTime()),
                player,
                Timestamp.from(time.now()));
    }

    private void eligible(long id, String region) {
        var p = access.lockPlayer(id);
        access.requireNoBattle(p);
        check(
                p.getRealmOrder() >= roster.region(region).path("requiredRealmOrder").asInt(),
                "境界未达秘境要求");
        check(roster.teamOf(id) == null, "已在队伍中");
    }

    private void add(long id, long player, boolean leader) {
        db.update(
                "INSERT INTO secret_team_members(team_id,player_id,ready,joined_at) VALUES"
                    + " (?,?,?,clock_timestamp())",
                id,
                player,
                leader);
        db.update(
                "UPDATE secret_team_invites SET status='EXPIRED' WHERE to_player_id=? AND"
                    + " status='PENDING'",
                player);
    }

    public TeamSnapshot create(Create req) {
        long me = access.currentId();
        eligible(me, req.regionCode());
        check(req.maxMembers() >= 2 && req.maxMembers() <= 4, "队伍限 2 至 4 人");
        String title = Objects.requireNonNullElse(req.title(), "").strip();
        check(
                !title.isBlank()
                        && title.length() <= 40
                        && title.chars().noneMatch(Character::isISOControl),
                "宣言限 1 至 40 字");
        moderation.check(access.lockPlayer(me).getUserId(), me, ModerationScene.TEAM_TITLE, title);
        String pin = Objects.requireNonNullElse(req.passcode(), "");
        check(pin.isEmpty() || pin.matches("[0-9]{4}"), "暗号须为 4 位数字");
        String letters = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        for (int attempt = 0; attempt < 5; attempt++) {
            var code = new StringBuilder();
            for (int k = 0; k < 6; k++)
                code.append(letters.charAt(random.nextInt(letters.length())));
            var ids =
                    db.queryForList(
                            """
INSERT INTO secret_teams(team_code,region_code,title,leader_player_id,key_bearer_player_id,max_members,passcode)
VALUES (?,?,?,?,?,?,?) ON CONFLICT(team_code) DO NOTHING RETURNING id
""",
                            Long.class,
                            code.toString(),
                            req.regionCode(),
                            title,
                            me,
                            me,
                            req.maxMembers(),
                            pin.isEmpty() ? null : pin);
            if (ids.isEmpty()) continue;
            add(ids.getFirst(), me, true);
            return roster.publish(ids.getFirst());
        }
        throw new IllegalStateException("房号暂不可用");
    }

    public TeamSnapshot join(Join req) {
        Long id = req.teamId();
        if (id == null)
            id =
                    db.queryForObject(
                            "SELECT max(id) FROM secret_teams WHERE team_code=?",
                            Long.class,
                            Objects.requireNonNullElse(req.teamCode(), "")
                                    .strip()
                                    .toUpperCase(Locale.ROOT));
        check(id != null, "房号不存在");
        var team = roster.open(id);
        if (team.requiresPasscode())
            check(
                    Objects.equals(
                            db.queryForObject(
                                    "SELECT passcode FROM secret_teams WHERE id=?",
                                    String.class,
                                    id),
                            req.passcode()),
                    "暗号不符");
        return joinTeam(team, access.currentId());
    }

    private TeamSnapshot joinTeam(TeamSnapshot team, long me) {
        check(!team.full(), "队伍已满");
        eligible(me, team.regionCode());
        add(team.teamId(), me, false);
        return roster.publish(team.teamId());
    }

    private TeamSnapshot mine(long me) {
        var team = roster.open(roster.required(me));
        check(team.ids().contains(me), "已离开队伍");
        return team;
    }

    public Invite invite(long target) {
        long me = access.currentId();
        var team = mine(me);
        team.requireLeader(me);
        check(!team.full(), "队伍已满");
        check(sockets.online().players().stream().anyMatch(p -> p.playerId() == target), "道友不在线");
        eligible(target, team.regionCode());
        var now = time.now();
        check(
                pending(target).stream().noneMatch(i -> i.teamCode().equals(team.teamCode())),
                "已邀请，请稍候");
        long id =
                db.queryForObject(
                        "INSERT INTO"
                            + " secret_team_invites(team_id,from_player_id,to_player_id,expires_at)"
                            + " VALUES(?,?,?,?) RETURNING id",
                        Long.class,
                        team.teamId(),
                        me,
                        target,
                        Timestamp.from(now.plusSeconds(180)));
        var invite =
                pending(target).stream().filter(i -> i.inviteId() == id).findFirst().orElseThrow();
        roster.send(target, "TEAM_INVITE", invite);
        return invite;
    }

    public TeamSnapshot respond(long id, boolean accept) {
        long me = access.currentId();
        Long room =
                db.queryForObject(
                        "SELECT max(team_id) FROM secret_team_invites WHERE id=? AND"
                            + " to_player_id=?",
                        Long.class,
                        id,
                        me);
        check(room != null, "邀请不存在");
        var team = roster.open(room);
        access.lockPlayer(me);
        check(
                db.update(
                                "UPDATE secret_team_invites SET status=? WHERE id=? AND"
                                    + " status='PENDING' AND expires_at>?",
                                accept ? "ACCEPTED" : "DECLINED",
                                id,
                                Timestamp.from(time.now()))
                        == 1,
                "邀请已失效");
        return accept ? joinTeam(team, me) : null;
    }

    public TeamSnapshot ready(boolean ready) {
        long me = access.currentId();
        var team = mine(me);
        if (ready) access.requireNoBattle(access.lockPlayer(me));
        db.update(
                "UPDATE secret_team_members SET ready=? WHERE team_id=? AND player_id=?",
                ready,
                team.teamId(),
                me);
        return roster.publish(team.teamId());
    }

    public TeamSnapshot keyBearer(long target) {
        long me = access.currentId();
        var team = mine(me);
        team.requireLeader(me);
        check(
                team.members().stream().anyMatch(m -> m.playerId() == target && m.keyCount() > 0),
                "请选择有钥匙的队员");
        db.update(
                "UPDATE secret_teams SET key_bearer_player_id=? WHERE id=?", target, team.teamId());
        // A new payer must explicitly confirm readiness after being designated.
        if (target != me && target != team.keyBearerPlayerId())
            db.update("UPDATE secret_team_members SET ready=false WHERE player_id=?", target);
        return roster.publish(team.teamId());
    }

    public TeamSnapshot remove(Long kick) {
        long me = access.currentId();
        var team = mine(me);
        long id = team.teamId();
        long target = kick == null ? me : kick;
        if (kick != null) {
            team.requireLeader(me);
            check(target != me && team.ids().contains(target), "请选择其他队员");
        }
        var left = team.members().stream().filter(m -> m.playerId() != target).toList();
        if (left.isEmpty() || (kick == null && left.size() == 1)) {
            db.update("DELETE FROM secret_teams WHERE id=?", id);
            team.ids().forEach(p -> roster.send(p, "TEAM_UPDATE", null));
            return null;
        }
        db.update("DELETE FROM secret_team_members WHERE team_id=? AND player_id=?", id, target);
        long leader =
                target == team.leaderPlayerId()
                        ? left.getFirst().playerId()
                        : team.leaderPlayerId();
        db.update(
                "UPDATE secret_teams SET leader_player_id=?, key_bearer_player_id=? WHERE id=?",
                leader,
                target == team.keyBearerPlayerId() ? leader : team.keyBearerPlayerId(),
                id);
        if (target == team.leaderPlayerId())
            db.update(
                    "UPDATE secret_team_invites SET status='EXPIRED' WHERE team_id=? AND"
                        + " status='PENDING'",
                    id);
        roster.send(target, "TEAM_UPDATE", null);
        var updated = roster.publish(id);
        return kick == null ? null : updated;
    }
}
