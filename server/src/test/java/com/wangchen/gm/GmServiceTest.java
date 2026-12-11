package com.wangchen.gm;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.item.ItemGrantService;
import com.wangchen.player.PlayerAccess;
import com.wangchen.player.PlayerEntity;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.MockedStatic;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class GmServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");
    private static final long ACTOR = 7, TARGET = 42;
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final PlayerAccess access = mock(PlayerAccess.class);
    private final ItemGrantService items = mock(ItemGrantService.class);
    private final TimeProvider time = mock(TimeProvider.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final PlayerEntity player = new PlayerEntity();
    private final List<Object[]> updates = new ArrayList<>();
    private MockedStatic<StpUtil> login;
    private GameDataRegistry registry;
    private GmService service;

    @BeforeEach
    void setUp() {
        login = mockStatic(StpUtil.class);
        login.when(StpUtil::getLoginIdAsLong).thenReturn(ACTOR);
        when(jdbc.queryForList("SELECT status, role FROM users WHERE id = ?", ACTOR))
                .thenReturn(List.of(Map.of("status", 1, "role", "GM")));
        when(jdbc.update(anyString(), any(Object[].class))).thenAnswer(call -> {
            updates.add(call.getArguments());
            return 1;
        });
        when(time.now()).thenReturn(NOW);
        player.setId(TARGET);
        player.setUserId(99L);
        player.setExp(10L);
        player.setSpiritStones(20L);
        player.setStamina(95);
        player.setMaxStamina(100);
        player.setStaminaUpdatedAt(NOW.minusSeconds(650));
        when(access.lockPlayer(TARGET)).thenReturn(player);
        registry = spy(new GameDataRegistry(mapper, new DefaultResourceLoader()));
        registry.initialize();
        clearInvocations(registry);
        service = new GmService(jdbc, access, items, registry, mapper, time);
    }

    @AfterEach
    void closeLogin() { login.close(); }

    @Test
    void grantUsesTargetLockAndDatabaseRoleAndAuditsActualCappedResources() throws Exception {
        assertThat(service.grant(request(100L, 30L, Integer.MAX_VALUE, "elixir_hp_small", 2)))
                .containsEntry("playerId", TARGET).containsKey("message");
        var order = inOrder(jdbc, access, time, items);
        order.verify(jdbc).queryForList("SELECT status, role FROM users WHERE id = ?", ACTOR);
        order.verify(access).lockPlayer(TARGET);
        order.verify(access).requireNoBattle(player);
        order.verify(time).now();
        order.verify(jdbc).update(anyString(), any(Object[].class));
        order.verify(items).grant(TARGET, "elixir_hp_small", 2, NOW);
        order.verify(jdbc).update(anyString(), any(Object[].class));
        Object[] resourceUpdate = updates.getFirst();
        assertThat(resourceUpdate[0].toString()).contains("WHERE id = ? AND user_id = ?");
        assertThat(resourceUpdate).containsExactly(resourceUpdate[0], 110L, 50L, 100, Timestamp.from(NOW), TARGET, 99L);
        Object[] auditUpdate = updates.getLast();
        assertThat(auditUpdate[0].toString()).contains("INSERT INTO economy_logs", "'GM'");
        assertThat(auditUpdate[1]).isEqualTo(TARGET);
        assertThat(auditUpdate[2]).isEqualTo(30L);
        JsonNode audit = mapper.readTree((String) auditUpdate[3]);
        assertThat(audit.isArray()).isTrue();
        assertThat(audit.get(0).path("actorUserId").asLong()).isEqualTo(ACTOR);
        assertThat(audit.get(0).path("resources").path("exp").asLong()).isEqualTo(100);
        assertThat(audit.get(0).path("resources").path("spiritStones").asLong()).isEqualTo(30);
        assertThat(audit.get(0).path("resources").path("stamina").asInt()).isEqualTo(3);
        assertThat(audit.get(0).path("resources").path("staminaRecovered").asInt()).isEqualTo(2);
        assertThat(audit.get(1).path("itemCode").asText()).isEqualTo("elixir_hp_small");
        assertThat(audit.get(1).path("quantity").asInt()).isEqualTo(2);
        login.verify(StpUtil::getSession, never());
    }

    @Test
    void omittedItemQuantityDefaultsToOneAndOmittedStaminaPreservesRecoveryTime() {
        service.grant(request(null, null, null, "elixir_hp_small", null));
        verify(items).grant(TARGET, "elixir_hp_small", 1, NOW);
        assertThat(updates.getFirst()[4]).isEqualTo(Timestamp.from(player.getStaminaUpdatedAt()));
    }

    @Test
    void acceptsResourceAndQuantityUpperLimitsAndExplicitZeroStaminaSettlesRecovery() {
        service.grant(request(1_000_000_000L, 1_000_000_000L, 0, "elixir_hp_small", 100));
        assertThat(updates.getFirst()[1]).isEqualTo(1_000_000_010L);
        assertThat(updates.getFirst()[2]).isEqualTo(1_000_000_020L);
        assertThat(updates.getFirst()[3]).isEqualTo(97);
        assertThat(updates.getFirst()[4]).isEqualTo(Timestamp.from(NOW.minusSeconds(50)));
        verify(items).grant(TARGET, "elixir_hp_small", 100, NOW);
    }

    @Test
    void roleIsReadAgainOnEveryOperationAndRevokedGmIsImmediatelyRejected() {
        service.grant(request(1L, null, null, null, null));
        clearInvocations(access, items);
        when(jdbc.queryForList("SELECT status, role FROM users WHERE id = ?", ACTOR))
                .thenReturn(List.of(Map.of("status", 1, "role", "PLAYER")));
        assertStatus(403, () -> service.grant(request(1L, null, null, null, null)));
        assertStatus(403, service::reload);
        verifyNoInteractions(access, items);
        verify(registry, never()).reload();
        assertThat(updates).hasSize(2);
    }

    @Test
    void disabledGmAndDeletedAccountCannotGrantOrReload() {
        when(jdbc.queryForList("SELECT status, role FROM users WHERE id = ?", ACTOR))
                .thenReturn(List.of(Map.of("status", 0, "role", "GM")));
        assertStatus(403, () -> service.grant(request(1L, null, null, null, null)));
        assertStatus(403, service::reload);
        when(jdbc.queryForList("SELECT status, role FROM users WHERE id = ?", ACTOR)).thenReturn(List.of());
        assertStatus(401, () -> service.grant(request(1L, null, null, null, null)));
        assertStatus(401, service::reload);
        verifyNoInteractions(access, items);
        verify(registry, never()).reload();
        assertThat(updates).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("invalidRequests")
    void invalidGrantsNeverLockOrMutateTarget(GmGrantRequest request) {
        assertThatThrownBy(() -> service.grant(request)).isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getCode()).isIn(400, 40000));
        verifyNoInteractions(access, items);
        assertThat(updates).isEmpty();
    }

    static Stream<GmGrantRequest> invalidRequests() {
        return Stream.of(null, new GmGrantRequest(0, 1L, null, null, null, null),
                new GmGrantRequest(-1, 1L, null, null, null, null),
                request(null, null, null, null, null), request(0L, 0L, 0, null, null),
                request(-1L, null, null, null, null), request(null, -1L, null, null, null),
                request(null, null, -1, null, null), request(1_000_000_001L, null, null, null, null),
                request(null, 1_000_000_001L, null, null, null), request(Long.MAX_VALUE, null, null, null, null),
                request(1L, null, null, "", 1), request(1L, null, null, "  ", 1),
                request(1L, null, null, "missing_item", 1), request(1L, null, null, null, 1),
                request(null, null, null, "elixir_hp_small", 0),
                request(null, null, null, "elixir_hp_small", -1),
                request(null, null, null, "elixir_hp_small", 101));
    }

    @Test
    void absentTargetAndBattleTargetFailBeforeAnyMutation() {
        when(access.lockPlayer(TARGET)).thenThrow(new BusinessException(404, "角色不存在"));
        assertStatus(404, () -> service.grant(request(1L, null, null, null, null)));
        doReturn(player).when(access).lockPlayer(TARGET);
        doThrow(new BusinessException(409, "正在激战中")).when(access).requireNoBattle(player);
        assertStatus(409, () -> service.grant(request(1L, null, null, null, null)));
        verifyNoInteractions(items);
        assertThat(updates).isEmpty();
    }

    @Test
    void expAndStonesOverflowAreConflictsWithoutAnyWritesOrItemGrant() {
        player.setExp(Long.MAX_VALUE);
        assertStatus(409, () -> service.grant(request(1L, 1L, 1, "elixir_hp_small", 1)));
        player.setExp(10L);
        player.setSpiritStones(Long.MAX_VALUE);
        assertStatus(409, () -> service.grant(request(1L, 1L, 1, "elixir_hp_small", 1)));
        verifyNoInteractions(items);
        assertThat(updates).isEmpty();
    }

    @Test
    void itemStackOverflowIsTranslatedToConflictAndNeverAuditedAsSuccessful() {
        doThrow(new DataIntegrityViolationException("integer out of range")).when(items)
                .grant(TARGET, "elixir_hp_small", 1, NOW);
        assertStatus(409, () -> service.grant(request(1L, 1L, null, "elixir_hp_small", 1)));
        assertThat(updates).hasSize(1);
    }

    @Test
    void returnsRegistryVersionWithoutEconomyAuditForReload() {
        assertThat(service.reload()).containsEntry("versionHash", registry.bundle().get("versionHash"));
        verify(registry).reload();
        verifyNoInteractions(access, items);
        assertThat(updates).isEmpty();
    }

    private static GmGrantRequest request(Long exp, Long stones, Integer stamina, String item, Integer quantity) {
        return new GmGrantRequest(TARGET, exp, stones, stamina, item, quantity);
    }

    private static void assertStatus(int status, org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getCode()).isEqualTo(status));
    }
}
