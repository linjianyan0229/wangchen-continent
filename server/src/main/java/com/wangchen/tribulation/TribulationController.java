package com.wangchen.tribulation;

import com.wangchen.common.ApiResponse;
import com.wangchen.common.BusinessException;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping({"/api/v1/player/tribulation", "/api/player/tribulation"})
public class TribulationController {
    private final TribulationService service;

    public TribulationController(TribulationService service) {
        this.service = service;
    }

    @GetMapping("/current")
    public ApiResponse<Map<String, Object>> current() {
        return ApiResponse.ok(service.current());
    }

    @PostMapping("/start")
    public ApiResponse<Map<String, Object>> start(@RequestBody TribulationStartRequest request) {
        if (request == null) throw new BusinessException(400, "请提交渡劫叩关参数");
        return ApiResponse.ok(service.start(request));
    }

    @PostMapping("/action")
    public ApiResponse<Map<String, Object>> action(@RequestBody TribulationActionRequest request) {
        if (request == null || request.actionType() == null || request.actionType().isBlank())
            throw new BusinessException(400, "请提交渡劫动作");
        return ApiResponse.ok(service.action(request));
    }
}
