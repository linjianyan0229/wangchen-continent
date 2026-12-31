package com.wangchen.battle.ws;

import cn.dev33.satoken.exception.NotLoginException;
import cn.dev33.satoken.stp.StpUtil;
import com.wangchen.auth.UserEntity;
import com.wangchen.auth.UserMapper;
import com.wangchen.common.BusinessException;
import com.wangchen.player.PlayerEntity;
import com.wangchen.player.PlayerMapper;
import org.springframework.stereotype.Component;

@Component
public class WsAuthenticator {
    private final UserMapper users;
    private final PlayerMapper players;

    public WsAuthenticator(UserMapper users, PlayerMapper players) {
        this.users = users;
        this.players = players;
    }

    WsIdentity authenticate(String token) {
        if (token == null || token.isBlank() || token.length() > 512) throw unauthorized();
        long userId;
        try {
            Object loginId = StpUtil.getLoginIdByToken(token);
            if (loginId == null) throw unauthorized();
            userId = Long.parseLong(loginId.toString());
            StpUtil.getStpLogic().checkActiveTimeout(token);
        } catch (NumberFormatException | NotLoginException exception) {
            throw unauthorized();
        }
        if (userId <= 0) throw unauthorized();
        UserEntity user = users.selectById(userId);
        if (user == null) throw unauthorized();
        if (!Integer.valueOf(1).equals(user.getStatus())) {
            throw new BusinessException(40300, "账号已停用");
        }
        var session = StpUtil.getSessionByLoginId(userId, false);
        if ("ADMIN".equals(user.getRole()) || (session != null && "ADMIN".equals(session.get("role")))) {
            throw new BusinessException(40300, "管理账号无法进入游戏");
        }
        PlayerEntity player = players.selectByUserId(userId);
        if (player == null || player.getId() == null) {
            throw new BusinessException(40400, "尚未创建角色");
        }
        return new WsIdentity(token, userId, player.getId());
    }

    void revalidate(WsIdentity bound) {
        if (bound == null) throw unauthorized();
        WsIdentity current = authenticate(bound.token());
        if (current.userId() != bound.userId() || current.playerId() != bound.playerId()) {
            throw unauthorized();
        }
    }

    void received(WsIdentity bound) {
        revalidate(bound);
        StpUtil.getStpLogic().updateLastActiveToNow(bound.token());
    }

    private static BusinessException unauthorized() {
        return new BusinessException(40100, "登录已失效，请重新登录");
    }
}
