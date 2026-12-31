package com.wangchen.battle.ws;

import cn.dev33.satoken.config.SaTokenConfig;
import cn.dev33.satoken.dao.SaTokenDao;
import cn.dev33.satoken.stp.StpLogic;
import cn.dev33.satoken.stp.StpUtil;
import com.wangchen.auth.UserEntity;
import com.wangchen.auth.UserMapper;
import com.wangchen.common.BusinessException;
import com.wangchen.player.PlayerEntity;
import com.wangchen.player.PlayerMapper;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class WsAuthenticatorTest {
    private StpLogic original;
    private StpLogic logic;
    private WsAuthenticator auth;
    private UserMapper users;
    private PlayerMapper players;
    private UserEntity user;
    private PlayerEntity player;
    private String token;

    @BeforeEach
    void setup() {
        original = StpUtil.getStpLogic();
        logic = new StpLogic("ws-test-" + UUID.randomUUID());
        logic.setConfig(new SaTokenConfig().setIsPrint(false).setIsConcurrent(false).setIsShare(false)
                .setActiveTimeout(86_400).setTimeout(604_800));
        StpUtil.setStpLogic(logic);
        users = mock(UserMapper.class);
        players = mock(PlayerMapper.class);
        auth = new WsAuthenticator(users, players);
        user = new UserEntity();
        user.setId(7L);
        user.setStatus(1);
        player = new PlayerEntity();
        player.setId(42L);
        player.setUserId(7L);
        when(users.selectById(7L)).thenReturn(user);
        when(players.selectByUserId(7L)).thenReturn(player);
        token = logic.createLoginSession(7L);
    }

    @AfterEach
    void restore() {
        logic.logout(7L);
        StpUtil.setStpLogic(original);
    }

    @Test
    void resolvesTokenUserToPlayerAndWorksOnAThreadWithoutHttpContext() throws Exception {
        try (var executor = Executors.newSingleThreadExecutor()) {
            WsIdentity identity = executor.submit(() -> auth.authenticate(token)).get(5, TimeUnit.SECONDS);
            assertThat(identity.userId()).isEqualTo(7L);
            assertThat(identity.playerId()).isEqualTo(42L);
            assertThat(identity.token()).isEqualTo(token);
            executor.submit(() -> auth.received(identity)).get(5, TimeUnit.SECONDS);
            assertThat(identity.toString()).doesNotContain(token);
        }
        verify(users, times(2)).selectById(7L);
        verify(players, times(2)).selectByUserId(7L);
    }

    @Test
    void missingBlankMalformedAndUnknownTokensDoNotQueryUsers() {
        for (String candidate : new String[] {null, "", " ", "unknown", "x".repeat(513)}) {
            assertCode(() -> auth.authenticate(candidate), 40100);
        }
        verifyNoInteractions(users, players);
    }

    @Test
    void disabledOrDeletedUserCannotConnect() {
        user.setStatus(0);
        assertCode(() -> auth.authenticate(token), 40300);
        when(users.selectById(7L)).thenReturn(null);
        assertCode(() -> auth.authenticate(token), 40100);
        verifyNoInteractions(players);
    }

    @Test
    void adminCannotConnectEvenWithAnExistingCharacterOrAfterDemotion() {
        user.setRole("ADMIN");
        assertCode(() -> auth.authenticate(token), 40300);
        logic.getSessionByLoginId(7L).set("role", "ADMIN");
        user.setRole("PLAYER");
        assertCode(() -> auth.authenticate(token), 40300);
        verifyNoInteractions(players);
    }

    @Test
    void missingPlayerIsRejected() {
        when(players.selectByUserId(7L)).thenReturn(null);
        assertCode(() -> auth.authenticate(token), 40400);
    }

    @Test
    void logoutInvalidatesTheBoundTokenOnNextMessage() {
        WsIdentity identity = auth.authenticate(token);
        logic.logoutByTokenValue(token);
        assertCode(() -> auth.received(identity), 40100);
    }

    @Test
    void replacementLoginInvalidatesOldToken() {
        WsIdentity old = auth.authenticate(token);
        String next = logic.createLoginSession(7L);
        assertThat(next).isNotEqualTo(token);
        assertCode(() -> auth.revalidate(old), 40100);
        assertThat(auth.authenticate(next).playerId()).isEqualTo(42L);
    }

    @Test
    void accountAndPlayerAreRecheckedOnEveryMessage() {
        WsIdentity identity = auth.authenticate(token);
        user.setStatus(0);
        assertCode(() -> auth.received(identity), 40300);
        user.setStatus(1);
        player.setId(99L);
        assertCode(() -> auth.received(identity), 40100);
        verify(users, times(3)).selectById(7L);
        verify(players, times(2)).selectByUserId(7L);
    }

    @Test
    void expiredTokenCannotAuthenticate() {
        SaTokenDao dao = logic.getSaTokenDao();
        String key = logic.splicingKeyTokenValue(token);
        assertThat(dao.get(key)).isEqualTo("7");
        // The real in-memory DAO expires only when deadline < now, not deadline == now.
        // A negative TTL other than the -1 (never-expire) sentinel puts it safely in the past.
        dao.updateTimeout(key, -TimeUnit.DAYS.toSeconds(1));
        assertCode(() -> auth.authenticate(token), 40100);
        assertThat(dao.getTimeout(key)).isEqualTo(SaTokenDao.NOT_VALUE_EXPIRE);
        verifyNoInteractions(users, players);
    }

    @Test
    void inactiveTokenIsRejectedWithoutAnyThreadContext() {
        logic.getSaTokenDao().update(logic.splicingKeyLastActiveTime(token),
                (System.currentTimeMillis() - TimeUnit.DAYS.toMillis(2)) + ",null");
        assertCode(() -> auth.authenticate(token), 40100);
    }

    private void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, int code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
                exception -> assertThat(exception.getCode()).isEqualTo(code));
    }
}
