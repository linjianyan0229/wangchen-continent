package com.wangchen.player;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.auth.UserEntity;
import com.wangchen.auth.UserMapper;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.idle.StaminaSettings;
import com.wangchen.skill.CultivationEffects;
import java.time.Instant;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class PlayerServiceTest {
    @Test
    void meReturnsConfiguredIntervalAndMappedSectIdentity() {
        var players = mock(PlayerMapper.class);
        var users = mock(UserMapper.class);
        var jdbc = mock(JdbcTemplate.class);
        var cultivation = mock(CultivationEffects.class);
        var registry = new GameDataRegistry(new ObjectMapper(), new DefaultResourceLoader());
        registry.initialize();
        var player = new PlayerEntity();
        player.setId(42L);
        player.setUserId(7L);
        player.setRealmOrder(1);
        player.setIdleRegionCode("wild_bluestone");
        player.setStamina(40);
        player.setMaxStamina(100);
        player.setStaminaUpdatedAt(Instant.parse("2026-12-11T00:00:00Z"));
        player.setSectName("青云宗");
        player.setSectTitle("内门弟子");
        var user = new UserEntity();
        user.setStatus(1);
        when(users.selectById(7L)).thenReturn(user);
        when(players.selectByUserId(7L)).thenReturn(player);
        when(cultivation.idleExpMultiplier(42L)).thenReturn(BigDecimal.ONE);
        var clock = mock(TimeProvider.class);
        when(clock.now()).thenReturn(Instant.parse("2026-12-11T00:01:34Z"));
        player.setIdleExpRemainder(new BigDecimal(".284"));
        player.setIdleStonesRemainder(new BigDecimal(".510"));
        var service = new PlayerService(players, users, jdbc, clock, registry, cultivation,
                new StaminaSettings(7));
        try (var login = mockStatic(StpUtil.class)) {
            login.when(StpUtil::getLoginIdAsLong).thenReturn(7L);
            assertThat(service.me()).containsEntry("staminaRecoverySeconds", 7L)
                    .containsEntry("idleServerTime", clock.now().toEpochMilli())
                    .containsEntry("idleExpRemainder", new BigDecimal(".284"))
                    .containsEntry("idleStonesRemainder", new BigDecimal(".510"))
                    .containsEntry("sectName", "青云宗").containsEntry("sectTitle", "内门弟子");
        }
        var fresh = new PlayerEntity();
        assertThat(fresh.getSectName()).isEqualTo("散修");
        assertThat(fresh.getSectTitle()).isEqualTo("无门无派");
    }
}
