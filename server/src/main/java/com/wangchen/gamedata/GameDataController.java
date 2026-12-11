package com.wangchen.gamedata;

import com.wangchen.common.ApiResponse;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/game-data")
public class GameDataController {
    private final GameDataRegistry registry;

    public GameDataController(GameDataRegistry registry) {
        this.registry = registry;
    }

    @GetMapping("/bundle")
    public ResponseEntity<ApiResponse<Map<String, Object>>> bundle() {
        Map<String, Object> bundle = registry.bundle();
        return ResponseEntity.ok().cacheControl(CacheControl.noCache())
                .eTag(bundle.get("versionHash").toString()).body(ApiResponse.ok(bundle));
    }
}
