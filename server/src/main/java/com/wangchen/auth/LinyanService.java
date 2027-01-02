package com.wangchen.auth;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.common.WithAiNotice;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

import static com.wangchen.auth.LinyanClient.invalidTicket;
import static java.nio.charset.StandardCharsets.UTF_8;

@Service
public class LinyanService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final LinyanClient client;
    private final LinyanPushVerifier verifier;
    private final TimeProvider time;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final UserMapper users;
    private final AuthService auth;

    LinyanService(LinyanClient client, LinyanPushVerifier verifier, TimeProvider time, JdbcTemplate jdbc,
                  TransactionTemplate transactions, UserMapper users, AuthService auth) {
        this.client = client;
        this.verifier = verifier;
        this.time = time;
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.users = users;
        this.auth = auth;
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PlatformPushResponse(boolean ok, String playerId, String sessionToken) implements WithAiNotice {}

    @Transactional
    public PlatformPushResponse push(HttpHeaders headers, byte[] raw) {
        String gameId = client.gameId();
        var push = verifier.verify(headers, raw, gameId, client.slug());
        // The last second in the permitted timestamp window is inclusive.
        if (!reserve(gameId, "nonce", push.nonce(), null, Instant.ofEpochSecond(push.expiresAt() + 1))) {
            throw LinyanPushVerifier.unauthorized();
        }
        if ("HANDSHAKE".equals(push.event())) return new PlatformPushResponse(true, null, null);
        UserEntity user = account(gameId, push.openId());
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String code = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        if (!reserve(gameId, "launch", code, user.getId(), time.now().plusSeconds(60))) throw invalidTicket();
        return new PlatformPushResponse(true, user.getId().toString(), code);
    }

    public Map<String, Object> login(String code, String ticket, String requestedGame, String ip) {
        String gameId = client.gameId();
        if (code != null) {
            if (ticket != null || !code.matches("[A-Za-z0-9_-]{43}")
                    || (requestedGame != null && !gameId.equals(requestedGame))) throw invalidTicket();
            return transactions.execute(status -> {
                var ids = jdbc.queryForList("""
                        DELETE FROM linyan_once
                        WHERE game_id=? AND purpose='launch' AND digest=? AND expires_at>?
                        RETURNING user_id
                        """, Long.class, gameId, digest(code), Timestamp.from(time.now()));
                if (ids.size() != 1) throw invalidTicket();
                return auth.loginPlatform(lockedUser(ids.getFirst()), ip);
            });
        }
        if (!gameId.equals(requestedGame) || !valid(ticket, 2048)) throw invalidTicket();
        // Do not hold a database connection while talking to the platform.
        String openId = client.exchange(ticket);
        Map<String, Object> result = transactions.execute(status -> {
            if (!reserve(gameId, "ticket", ticket, null, time.now().plusSeconds(60))) throw invalidTicket();
            return auth.loginPlatform(account(gameId, openId), ip);
        });
        client.acknowledge(openId, (Long) result.get("userId"));
        return result;
    }

    private UserEntity account(String gameId, String openId) {
        if (!valid(openId, 255)) throw invalidTicket();
        // Returning accounts need no INSERT. Concurrent first launches converge on the unique identity.
        var ids = identity(gameId, openId);
        if (ids.isEmpty()) {
            jdbc.update("""
                INSERT INTO users (username, password_hash, role, status, created_at, linyan_game_id, linyan_open_id)
                VALUES (?, '!', 'PLAYER', 1, ?, ?, ?) ON CONFLICT (linyan_game_id, linyan_open_id) DO NOTHING
                """, UUID.randomUUID().toString().replace("-", ""), Timestamp.from(time.now()), gameId, openId);
            ids = identity(gameId, openId);
        }
        if (ids.size() != 1) throw invalidTicket();
        return lockedUser(ids.getFirst());
    }

    private java.util.List<Long> identity(String gameId, String openId) {
        return jdbc.queryForList("SELECT id FROM users WHERE linyan_game_id=? AND linyan_open_id=?",
                Long.class, gameId, openId);
    }

    private UserEntity lockedUser(long id) {
        if (users.lockById(id) == null) throw invalidTicket();
        UserEntity user = users.selectById(id);
        if (!Integer.valueOf(1).equals(user.getStatus())) throw new BusinessException(403, "账号已停用");
        return user;
    }

    private boolean reserve(String gameId, String purpose, String value, Long userId, Instant until) {
        return jdbc.update("""
                INSERT INTO linyan_once (game_id, purpose, digest, user_id, expires_at)
                VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
                """, gameId, purpose, digest(value), userId, Timestamp.from(until)) == 1;
    }

    @Scheduled(initialDelay = 60000, fixedDelay = 60000)
    public void expire() {
        jdbc.update("DELETE FROM linyan_once WHERE expires_at <= ?", Timestamp.from(time.now()));
    }

    private static boolean valid(String value, int limit) {
        return value != null && !value.isBlank() && value.length() <= limit
                && value.codePoints().noneMatch(Character::isISOControl);
    }

    private static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
