package com.wangchen.auth;

import cn.dev33.satoken.stp.StpUtil;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.player.PlayerMapper;
import com.wangchen.battle.ws.OnlineIdentityChanged;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Map;

@Service
public class AuthService {
    private final UserMapper userMapper;
    private final PlayerMapper playerMapper;
    private final TimeProvider timeProvider;
    private final boolean firstUserGm;
    private final PasswordEncoder passwordEncoder;
    private final String missingUserHash;
    private ApplicationEventPublisher events;

    @Autowired
    public void setEvents(ApplicationEventPublisher events) { this.events = events; }

    public AuthService(UserMapper userMapper, PlayerMapper playerMapper, TimeProvider timeProvider,
                       PasswordEncoder passwordEncoder,
                       @Value("${wangchen.auth.first-user-gm:false}") boolean firstUserGm) {
        this.userMapper = userMapper;
        this.playerMapper = playerMapper;
        this.timeProvider = timeProvider;
        this.passwordEncoder = passwordEncoder;
        this.missingUserHash = passwordEncoder.encode("unavailable-account");
        this.firstUserGm = firstUserGm;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> register(String suppliedUsername, String password) {
        String username = normalizeUsername(suppliedUsername);
        validatePassword(password);
        String passwordHash = passwordEncoder.encode(password);

        String role = "PLAYER";
        if (firstUserGm) {
            // Count only after obtaining a database-wide registration lock.
            userMapper.lockRegistrationTable();
            if (userMapper.selectCount(null) == 0) {
                role = "GM";
            }
        }

        UserEntity user = new UserEntity();
        user.setUsername(username);
        user.setPasswordHash(passwordHash);
        user.setRole(role);
        user.setStatus(1);
        user.setCreatedAt(timeProvider.now());
        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException exception) {
            throw new BusinessException(409, "账号已被使用");
        }
        // Registration deliberately does not create an authenticated session.
        return Map.of("userId", user.getId(), "username", username, "role", role);
    }

    public Map<String, Object> login(String suppliedUsername, String password) {
        String username = normalizeUsername(suppliedUsername);
        validatePassword(password);
        UserEntity user = userMapper.selectByUsername(username);
        String encoded = user == null ? missingUserHash : user.getPasswordHash();
        boolean matches = passwordEncoder.matches(password, encoded);
        if (user == null || !matches) {
            throw new BusinessException(401, "账号或密码错误");
        }
        if (!Integer.valueOf(1).equals(user.getStatus())) {
            throw new BusinessException(403, "账号已停用");
        }

        boolean hasPlayer = playerMapper.selectByUserId(user.getId()) != null;
        StpUtil.login(user.getId());
        StpUtil.getSession().set("role", user.getRole());
        if (events != null) events.publishEvent(new OnlineIdentityChanged(user.getId()));
        return Map.of(
                "tokenName", StpUtil.getTokenName(),
                "tokenValue", StpUtil.getTokenValue(),
                "userId", user.getId(),
                "role", user.getRole(),
                "hasPlayer", hasPlayer);
    }

    public void logout() {
        StpUtil.checkLogin();
        long userId = StpUtil.getLoginIdAsLong();
        StpUtil.logout();
        if (events != null) events.publishEvent(new OnlineIdentityChanged(userId));
    }

    private static String normalizeUsername(String suppliedUsername) {
        if (suppliedUsername == null) {
            throw new BusinessException(400, "请输入账号");
        }
        String username = suppliedUsername.strip();
        int length = username.codePointCount(0, username.length());
        if (length < 3 || length > 32 || username.codePoints().anyMatch(Character::isISOControl)) {
            throw new BusinessException(400, "账号须为 3 至 32 个字符，且不能包含控制字符");
        }
        return username;
    }

    private static void validatePassword(String password) {
        if (password == null || password.isBlank()) {
            throw new BusinessException(400, "请输入密码");
        }
        if (password.codePointCount(0, password.length()) < 8) {
            throw new BusinessException(400, "密码至少需要 8 个字符");
        }
        // Never trim passwords or silently truncate BCrypt's UTF-8 input.
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BusinessException(400, "密码 UTF-8 编码长度不能超过 72 字节");
        }
    }
}
