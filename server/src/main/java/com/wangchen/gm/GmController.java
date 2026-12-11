package com.wangchen.gm;

import com.wangchen.common.ApiResponse;
import java.util.Map;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/gm")
public class GmController {
    private final GmService service;

    public GmController(GmService service) { this.service = service; }

    @PostMapping("/grant")
    public ApiResponse<Map<String, Object>> grant(@RequestBody GmGrantRequest request) {
        return ApiResponse.ok(service.grant(request));
    }

    @PostMapping("/player-sect")
    public ApiResponse<Map<String, Object>> playerSect(@RequestBody GmPlayerSectRequest request) {
        return ApiResponse.ok(service.playerSect(request));
    }

    @PostMapping({"/reload-data", "/reload"})
    public ApiResponse<Map<String, Object>> reload() {
        return ApiResponse.ok(service.reload());
    }
}
