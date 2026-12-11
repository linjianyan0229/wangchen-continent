package com.wangchen.battle.ws;

import cn.dev33.satoken.stp.StpUtil;
import com.wangchen.common.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class OnlineController {
    private final CommunitySocketHandler community;
    private final WsAuthenticator authenticator;

    public OnlineController(CommunitySocketHandler community, WsAuthenticator authenticator) {
        this.community = community; this.authenticator = authenticator;
    }

    @GetMapping("/api/chat/online")
    public ApiResponse<CommunitySocketHandler.OnlineList> online() {
        authenticator.authenticate(StpUtil.getTokenValue());
        return ApiResponse.ok(community.online());
    }
}
