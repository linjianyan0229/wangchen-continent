package com.wangchen.ranking;

import cn.dev33.satoken.stp.StpUtil;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class RankingServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final RankingService service = new RankingService(jdbc, mock(GameDataRegistry.class), mock(TimeProvider.class));

    @ParameterizedTest
    @ValueSource(ints = {Integer.MIN_VALUE, 0, 101, Integer.MAX_VALUE})
    void rejectsLimitsOutsideOneToOneHundredBeforeQuery(int limit) {
        try (var login = mockStatic(StpUtil.class)) {
            login.when(StpUtil::getLoginIdAsLong).thenReturn(7L);
            assertStatus(400, () -> service.ranking(limit));
            verifyNoInteractions(jdbc);
        }
    }

    @Test
    void rejectsDeletedAndInactiveUsersAndUsersWithoutACharacter() {
        try (var login = mockStatic(StpUtil.class)) {
            login.when(StpUtil::getLoginIdAsLong).thenReturn(7L);
            when(jdbc.queryForList("SELECT status FROM users WHERE id = ?", Integer.class, 7L))
                    .thenReturn(List.of(), List.of(0), List.of(1));
            when(jdbc.queryForList("SELECT id FROM players WHERE user_id = ?", Long.class, 7L)).thenReturn(List.of());
            assertStatus(401, () -> service.ranking(50));
            assertStatus(403, () -> service.ranking(50));
            assertStatus(404, () -> service.ranking(50));
        }
    }

    @Test
    void rejectsUnknownBoardBeforeQuery() {
        try (var login = mockStatic(StpUtil.class)) {
            login.when(StpUtil::getLoginIdAsLong).thenReturn(7L);
            assertStatus(400, () -> service.ranking("UNKNOWN", 5));
            verifyNoInteractions(jdbc);
        }
    }

    private static void assertStatus(int status, Runnable operation) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getCode()).isEqualTo(status));
    }
}
