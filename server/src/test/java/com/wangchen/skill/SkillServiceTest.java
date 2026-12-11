package com.wangchen.skill;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.idle.IdleService;
import com.wangchen.player.PlayerAccess;
import com.wangchen.player.PlayerEntity;
import com.wangchen.player.PlayerStatCalculator;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class SkillServiceTest {
    private final PlayerAccess access = mock(PlayerAccess.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final IdleService idle = mock(IdleService.class);
    private final PlayerStatCalculator stats = mock(PlayerStatCalculator.class);
    private final PlayerEntity player = new PlayerEntity();
    private SkillService service;

    @BeforeEach
    void setUp() {
        GameDataRegistry registry = new GameDataRegistry(new ObjectMapper(), new DefaultResourceLoader());
        registry.initialize();
        player.setId(42L);
        player.setUserId(7L);
        player.setRealmOrder(3);
        when(access.lockCurrent()).thenReturn(player);
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<Long>>any(), eq(42L), anyString()))
                .thenReturn(List.of(9L));
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        service = new SkillService(access, jdbc, registry, idle, stats);
    }

    @Test
    void settlesUnderThePlayerLockBeforeClearingOldMainAndRecalculatingWithoutHealing() {
        assertThat(service.switchMain(" cult_azure_cloud ")).containsKey("message");
        var ordered = inOrder(access, jdbc, idle, stats);
        ordered.verify(access).lockCurrent();
        ordered.verify(access).requireNoBattle(player);
        ordered.verify(jdbc).query(contains("FOR UPDATE"),
                org.mockito.ArgumentMatchers.<RowMapper<Long>>any(), eq(42L), eq("cult_azure_cloud"));
        ordered.verify(idle).settle();
        ordered.verify(jdbc).update(contains("SET is_main_cultivation = FALSE"), eq(42L));
        ordered.verify(jdbc).update(contains("SET is_main_cultivation = TRUE"), eq(42L), eq("cult_azure_cloud"));
        ordered.verify(stats).recalculate(player, false);
    }

    @Test
    void rejectsUnlearnedAndRealmLockedSkillsBeforeSettlementOrWrites() {
        player.setRealmOrder(1);
        assertThatThrownBy(() -> service.switchMain("cult_azure_cloud"))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getCode()).isEqualTo(403));
        player.setRealmOrder(3);
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<Long>>any(), eq(42L), anyString()))
                .thenReturn(List.of());
        assertThatThrownBy(() -> service.switchMain("cult_azure_cloud"))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getCode()).isEqualTo(403));
        verifyNoInteractions(idle, stats);
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void wrongSkillTypesAndInvalidSlotNumbersCannotMutate() {
        assertThatThrownBy(() -> service.switchMain("skill_sword_qi")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.equipSlot("cult_basic_breath", 1)).isInstanceOf(BusinessException.class);
        for (int slot : new int[]{-1, 0, 5, Integer.MAX_VALUE}) {
            assertThatThrownBy(() -> service.equipSlot("skill_sword_qi", slot)).isInstanceOf(BusinessException.class);
        }
        verify(jdbc, never()).update(anyString(), any(Object[].class));
        verifyNoInteractions(idle, stats);
    }

    @Test
    void battleAndBlockedAccountFailuresStopBeforeSkillAccess() {
        doThrow(new BusinessException(409, "正在激战中")).when(access).requireNoBattle(player);
        assertThatThrownBy(() -> service.equipSlot("skill_sword_qi", 1)).isInstanceOf(BusinessException.class);
        when(access.lockCurrent()).thenThrow(new BusinessException(403, "账号已停用"));
        assertThatThrownBy(() -> service.switchMain("cult_azure_cloud")).isInstanceOf(BusinessException.class);
        verifyNoInteractions(jdbc, idle, stats);
    }

    @Test
    void slotAssignmentClearsBothOldLocationsFirstAndNullUnloads() {
        assertThat(service.equipSlot("skill_sword_qi", 4)).containsKey("message");
        var ordered = inOrder(jdbc);
        ordered.verify(jdbc).query(contains("FOR UPDATE"),
                org.mockito.ArgumentMatchers.<RowMapper<Long>>any(), eq(42L), eq("skill_sword_qi"));
        ordered.verify(jdbc).update(contains("(skill_code = ? OR combat_slot = ?)"), eq(42L), eq("skill_sword_qi"), eq(4));
        ordered.verify(jdbc).update(contains("SET combat_slot = ?"), eq(4), eq(42L), eq("skill_sword_qi"));
        assertThat(service.equipSlot("skill_sword_qi", null)).containsEntry("message", "已卸下「青锋剑气」");
        verifyNoInteractions(idle, stats);
    }

    @Test
    void starterShieldIsUsableAtRealmOne() {
        player.setRealmOrder(1);
        assertThat(service.equipSlot("skill_qi_shield", 2)).containsKey("message");
    }

    @Test
    void missingFinalWriteFailsInsteadOfReportingSuccess() {
        when(jdbc.update(contains("SET is_main_cultivation = TRUE"), eq(42L), eq("cult_azure_cloud")))
                .thenReturn(0);
        assertThatThrownBy(() -> service.switchMain("cult_azure_cloud"))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getCode()).isEqualTo(409));
        verifyNoInteractions(stats);
    }
}
