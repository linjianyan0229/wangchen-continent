package com.wangchen.gm;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.item.ItemGrantService;
import com.wangchen.player.PlayerAccess;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** Exercise failed reloads through GM authorization using the real snapshot registry. */
class GmReloadTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final Map<String, byte[]> files = new LinkedHashMap<>();
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final ResourceLoader loader = mock(ResourceLoader.class);
    private GameDataRegistry registry;
    private GmService service;

    @BeforeEach
    void initializeMutableConfigurationSource() throws IOException {
        for (String collection : List.of("realms", "regions", "skills", "items", "monsters", "events", "npcs",
                "story_lines", "bosses", "sets", "solo_dungeons")) {
            try (var input = new ClassPathResource("game-data/" + collection + ".json").getInputStream()) {
                files.put("classpath:game-data/" + collection + ".json", input.readAllBytes());
            }
        }
        when(loader.getResource(anyString())).thenAnswer(call -> new ByteArrayResource(files.get(call.getArgument(0, String.class))));
        when(jdbc.queryForList("SELECT status, role FROM users WHERE id = ?", 7L))
                .thenReturn(List.of(Map.of("status", 1, "role", "GM")));
        registry = new GameDataRegistry(mapper, loader);
        registry.initialize();
        service = new GmService(jdbc, mock(PlayerAccess.class), mock(ItemGrantService.class),
                registry, mapper, mock(TimeProvider.class));
        clearInvocations(loader);
    }

    @Test
    void invalidReferenceReloadReturns400AndPreservesEveryPublishedTable() throws IOException {
        Map<String, Object> before = registry.bundle();
        ArrayNode events = (ArrayNode) mapper.readTree(files.get("classpath:game-data/events.json"));
        ((ObjectNode) events.get(0)).put("regionCode", "missing_region");
        files.put("classpath:game-data/events.json", mapper.writeValueAsBytes(events));
        try (var login = mockStatic(StpUtil.class)) {
            login.when(StpUtil::getLoginIdAsLong).thenReturn(7L);
            assertThatThrownBy(service::reload).isInstanceOfSatisfying(BusinessException.class,
                    error -> assertThat(error.getCode()).isEqualTo(400));
        }
        assertThat(registry.bundle()).isEqualTo(before);
    }

    @Test
    void malformedJsonReloadPreservesSnapshotAndLaterValidReloadPublishesNewVersion() throws IOException {
        Map<String, Object> before = registry.bundle();
        byte[] original = files.get("classpath:game-data/items.json");
        files.put("classpath:game-data/items.json", "{broken".getBytes(StandardCharsets.UTF_8));
        try (var login = mockStatic(StpUtil.class)) {
            login.when(StpUtil::getLoginIdAsLong).thenReturn(7L);
            assertThatThrownBy(service::reload).isInstanceOfSatisfying(BusinessException.class,
                    error -> assertThat(error.getCode()).isEqualTo(400));
            assertThat(registry.bundle()).isEqualTo(before);
            ArrayNode items = (ArrayNode) mapper.readTree(original);
            ((ObjectNode) items.get(0)).put("name", "更新后的回春丹");
            files.put("classpath:game-data/items.json", mapper.writeValueAsBytes(items));
            Object published = service.reload().get("versionHash");
            assertThat(published).isNotEqualTo(before.get("versionHash"));
            assertThat(registry.bundle().get("versionHash")).isEqualTo(published);
        }
    }

    @Test
    void ordinaryAccountIsDeniedBeforeReadingAnyConfigurationFile() {
        when(jdbc.queryForList("SELECT status, role FROM users WHERE id = ?", 7L))
                .thenReturn(List.of(Map.of("status", 1, "role", "PLAYER")));
        try (var login = mockStatic(StpUtil.class)) {
            login.when(StpUtil::getLoginIdAsLong).thenReturn(7L);
            assertThatThrownBy(service::reload).isInstanceOfSatisfying(BusinessException.class,
                    error -> assertThat(error.getCode()).isEqualTo(403));
        }
        verifyNoInteractions(loader);
    }
}
