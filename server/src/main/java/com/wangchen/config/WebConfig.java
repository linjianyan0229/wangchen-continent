package com.wangchen.config;

import cn.dev33.satoken.interceptor.SaInterceptor;
import cn.dev33.satoken.stp.StpUtil;
import com.wangchen.admin.AdminController;
import com.wangchen.auth.AuthController;
import com.wangchen.auth.UserMapper;
import com.wangchen.common.BusinessException;
import java.util.Arrays;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Configuration
public class WebConfig implements WebMvcConfigurer {
    private final String[] origins;
    private final UserMapper users;

    public WebConfig(@Value("${wangchen.cors.allowed-origins}") String origins, UserMapper users) {
        this.users = users;
        this.origins = Arrays.stream(origins.split(",")).map(String::trim)
                .filter(value -> !value.isEmpty()).toArray(String[]::new);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new SaInterceptor(this::checkAccess) {
                    @Override
                    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
                            throws Exception {
                        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
                            return true;
                        }
                        if (handler instanceof HandlerMethod method && method.getBeanType() == AdminController.class) {
                            response.setHeader("Cache-Control", "no-store");
                        }
                        return super.preHandle(request, response, handler);
                    }
                })
                .addPathPatterns("/api/**")
                .excludePathPatterns("/api/auth/register", "/api/auth/login", "/api/game-data/bundle",
                        "/api/auth/linyan/push", "/api/auth/linyan/login");
    }

    private void checkAccess(Object handler) {
        StpUtil.checkLogin();
        if (!(handler instanceof HandlerMethod method)) return;
        // Logout must remain possible even after an account is disabled or demoted.
        if (method.getBeanType() == AuthController.class && method.getMethod().getName().equals("logout")) return;

        boolean adminEndpoint = method.getBeanType() == AdminController.class;
        boolean adminSession = "ADMIN".equals(StpUtil.getSession().get("role"));
        var user = users.selectAccess(StpUtil.getLoginIdAsLong());
        if (user == null) throw new BusinessException(401, "账号不存在，请重新登录");
        if (!Integer.valueOf(1).equals(user.getStatus())) throw new BusinessException(403, "账号已停用");
        // A change in either direction across the admin boundary requires a fresh login.
        if (adminSession != "ADMIN".equals(user.getRole())) throw new BusinessException(403, "权限已变更，请重新登录");
        if (adminEndpoint != adminSession) throw new BusinessException(403, "无权执行此操作");
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**").allowedOrigins(origins)
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("Content-Type", "satoken")
                .exposedHeaders("ETag").maxAge(3600);
    }
}

