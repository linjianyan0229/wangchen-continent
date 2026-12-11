package com.wangchen.skill;

import com.fasterxml.jackson.databind.JsonNode;
import com.wangchen.common.ApiResponse;
import com.wangchen.common.BusinessException;
import com.wangchen.player.PlayerService;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SkillController {
    private final SkillService skills;
    private final PlayerService players;

    public SkillController(SkillService skills, PlayerService players) {
        this.skills = skills;
        this.players = players;
    }

    @GetMapping({"/api/skills", "/api/skill"})
    public ApiResponse<Object> list() {
        return ApiResponse.ok(players.me().get("skills"));
    }

    @PostMapping({"/api/skills/main", "/api/skill/main"})
    public ApiResponse<Map<String, Object>> switchMain(@RequestBody MainRequest request) {
        if (request == null) throw new BusinessException(400, "请选择主修功法");
        return ApiResponse.ok(skills.switchMain(request.skillCode()));
    }

    @PostMapping({"/api/skills/equip-slot", "/api/skill/slot"})
    public ApiResponse<Map<String, Object>> equipSlot(@RequestBody SlotRequest request) {
        if (request == null) throw new BusinessException(400, "请选择战斗神通与槽位");
        JsonNode slot = request.slot();
        if (slot != null && !slot.isNull() && (!slot.isIntegralNumber() || !slot.canConvertToInt())) {
            throw new BusinessException(400, "神通槽位须为整数，或 null 卸下");
        }
        return ApiResponse.ok(skills.equipSlot(request.skillCode(),
                slot == null || slot.isNull() ? null : slot.intValue()));
    }

    public record MainRequest(String skillCode) { }
    public record SlotRequest(String skillCode, JsonNode slot) { }
}
