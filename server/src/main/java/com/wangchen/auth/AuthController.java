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

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @SaIgnore
    @PostMapping("/register")
    public ApiResponse<Map<String, Object>> register(@RequestBody Credentials request) {
        return ApiResponse.ok(authService.register(request.username(), request.password()));
    }

    @SaIgnore
    @PostMapping("/login")
    public ApiResponse<Map<String, Object>> login(@RequestBody Credentials request) {
        return ApiResponse.ok(authService.login(request.username(), request.password()));
    }

    @PostMapping("/logout")
    public ApiResponse<Void> logout() {
        authService.logout();
        return ApiResponse.ok(null);
    }

    public record Credentials(String username, String password) { }
}
