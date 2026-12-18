package com.wangchen.team;

import com.wangchen.common.ApiResponse;
import com.wangchen.raid.SecretRaidManager;
import com.wangchen.raid.SecretRaidSession.Snapshot;
import com.wangchen.team.TeamRoster.TeamSnapshot;
import com.wangchen.team.TeamService.*;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/team")
public class TeamController {
    private final TeamService teams;
    private final SecretRaidManager raids;

    public TeamController(TeamService teams, SecretRaidManager raids) {
        this.teams = teams;
        this.raids = raids;
    }

    public record Target(long targetPlayerId) {}

    public record Bearer(long playerId) {}

    public record Reply(boolean accept) {}

    public record Ready(boolean ready) {}

    @GetMapping("/lobby")
    public ApiResponse<Lobby> lobby(@RequestParam(required = false) String regionCode) {
        return ApiResponse.ok(teams.lobby(regionCode));
    }

    @PostMapping("/create")
    public ApiResponse<TeamSnapshot> create(@RequestBody Create body) {
        return ApiResponse.ok(teams.create(body));
    }

    @PostMapping("/join")
    public ApiResponse<TeamSnapshot> join(@RequestBody Join body) {
        return ApiResponse.ok(teams.join(body));
    }

    @PostMapping("/invite")
    public ApiResponse<Invite> invite(@RequestBody Target body) {
        return ApiResponse.ok(teams.invite(body.targetPlayerId()));
    }

    @PostMapping("/invite/{id}/respond")
    public ApiResponse<TeamSnapshot> respond(@PathVariable long id, @RequestBody Reply body) {
        return ApiResponse.ok(teams.respond(id, body.accept()));
    }

    @PostMapping("/ready")
    public ApiResponse<TeamSnapshot> ready(@RequestBody Ready body) {
        return ApiResponse.ok(teams.ready(body.ready()));
    }

    @PostMapping("/kick")
    public ApiResponse<TeamSnapshot> kick(@RequestBody Target body) {
        return ApiResponse.ok(teams.remove(body.targetPlayerId()));
    }

    @PostMapping("/key-bearer")
    public ApiResponse<TeamSnapshot> payer(@RequestBody Bearer body) {
        return ApiResponse.ok(teams.keyBearer(body.playerId()));
    }

    @PostMapping("/leave")
    public ApiResponse<TeamSnapshot> leave() {
        return ApiResponse.ok(teams.remove(null));
    }

    @PostMapping("/start")
    public ApiResponse<Snapshot> start() {
        return ApiResponse.ok(raids.start());
    }
}
