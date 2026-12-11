package com.wangchen.battle;

import cn.dev33.satoken.stp.StpUtil;
import com.wangchen.common.ApiResponse;
import com.wangchen.common.BusinessException;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/battle")
public class BattleController {
    private final BattleRoomManager rooms;
    private final JdbcTemplate jdbc;
    public BattleController(BattleRoomManager rooms, JdbcTemplate jdbc) { this.rooms = rooms; this.jdbc = jdbc; }

    @GetMapping("/current")
    public ApiResponse<Object> current() {
        List<Long> ids = jdbc.queryForList("SELECT p.id FROM players p JOIN users u ON u.id=p.user_id WHERE u.id=? AND u.status=1",
                Long.class, StpUtil.getLoginIdAsLong());
        if (ids.isEmpty()) throw new BusinessException(403, "账号已停用或尚未创建角色");
        return ApiResponse.ok(rooms.current(ids.getFirst()));
    }
}
