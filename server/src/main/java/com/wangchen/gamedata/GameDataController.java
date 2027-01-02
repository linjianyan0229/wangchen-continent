package com.wangchen.gamedata;

import com.wangchen.common.ApiResponse;
import com.wangchen.common.WithAiNotice;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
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

    public record NpcProfile(String code, String name, String title, String portrait, List<String> regionCodes,
                             String clue, String bio) {}
    public record StoryChapter(String eventCode, String flag, int chapter, String name, String regionCode,
                               int requiredRealmOrder, String summary) {}
    public record StoryLine(String code, String name, String npcCode, List<StoryChapter> chapters) {}
    public record SetBonus(int pieces, Map<String, Double> statPercent, Map<String, Double> specialEffects) {}
    public record EquipmentSet(String code, String name, List<SetBonus> bonuses) {}
    @Schema(additionalProperties = Schema.AdditionalPropertiesValue.TRUE)
    public record ItemDefinition(String code, String name, String category, String equipSlot, String setCode,
                                 int marketBasePrice) {}
    @Schema(additionalProperties = Schema.AdditionalPropertiesValue.TRUE)
    public record GameBundle(String versionHash, List<NpcProfile> npcs, List<StoryLine> storyLines, List<Map<String, Object>> bosses,
                             List<ItemDefinition> items, List<EquipmentSet> sets) {}
    public record GameBundleResponse(int code, String message, GameBundle data) implements WithAiNotice {}

    @GetMapping("/bundle")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = GameBundleResponse.class)))
    public ResponseEntity<ApiResponse<Map<String, Object>>> bundle() {
        Map<String, Object> bundle = registry.bundle();
        return ResponseEntity.ok().cacheControl(CacheControl.noCache())
                .eTag(bundle.get("versionHash").toString()).body(ApiResponse.ok(bundle));
    }
}
