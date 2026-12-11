package com.wangchen.auth;

import cn.dev33.satoken.annotation.SaIgnore;
import com.wangchen.common.ApiResponse;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService authService;
    private final ClientIpResolver ips;

    public AuthController(AuthService authService, ClientIpResolver ips) {
        this.authService = authService;
        this.ips = ips;
    }

    @SaIgnore
    @PostMapping("/register")
    public ApiResponse<Map<String, Object>> register(@RequestBody Credentials request, jakarta.servlet.http.HttpServletRequest http) {
        return ApiResponse.ok(authService.register(request.username(), request.password(), ips.resolve(http)));
    }

    @SaIgnore
    @PostMapping("/login")
    public ApiResponse<Map<String, Object>> login(@RequestBody Credentials request, jakarta.servlet.http.HttpServletRequest http) {
        return ApiResponse.ok(authService.login(request.username(), request.password(), ips.resolve(http)));
    }

    @PostMapping("/logout")
    public ApiResponse<Void> logout() {
        authService.logout();
        return ApiResponse.ok(null);
    }

    public record Credentials(String username, String password) { }
}
