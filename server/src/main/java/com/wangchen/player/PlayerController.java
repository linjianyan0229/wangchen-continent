package com.wangchen.player;

import com.wangchen.common.ApiResponse;
import com.wangchen.common.WithAiNotice;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/player")
public class PlayerController {
    private final PlayerService playerService;

    public PlayerController(PlayerService playerService) {
        this.playerService = playerService;
    }

    @PostMapping("/create")
    public ApiResponse<Map<String, Object>> create(@RequestBody CreatePlayerRequest request) {
        return ApiResponse.ok(playerService.create(request.daoName(), request.avatarCode()));
    }

    @Schema(additionalProperties = Schema.AdditionalPropertiesValue.TRUE)
    public record PlayerSnapshot(Map<String, Boolean> storyFlags, Map<String, Integer> metNpcs,
                                 Map<String, Integer> elixirUsage) {}
    public record PlayerSnapshotResponse(int code, String message, PlayerSnapshot data) implements WithAiNotice {}

    @GetMapping("/me")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = PlayerSnapshotResponse.class)))
    public ApiResponse<Map<String, Object>> me() {
        return ApiResponse.ok(playerService.me());
    }

    public record CreatePlayerRequest(String daoName, String avatarCode) { }
}
