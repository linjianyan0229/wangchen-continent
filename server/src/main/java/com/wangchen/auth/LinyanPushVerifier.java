package com.wangchen.auth;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;

import static java.nio.charset.StandardCharsets.UTF_8;

@Component
class LinyanPushVerifier {
    private final ObjectMapper mapper;
    private final TimeProvider clock;
    private final String mode;
    private final String key;

    LinyanPushVerifier(ObjectMapper mapper, TimeProvider clock, @Value("${linyan.auth-mode}") String mode,
                       @Value("${linyan.provider-key}") String key) {
        this.mapper = mapper;
        this.clock = clock;
        this.mode = mode;
        this.key = key;
    }

    record Push(String nonce, long expiresAt, String event, String openId) {}

    Push verify(HttpHeaders headers, byte[] raw, String gameId, String slug) {
        String timestamp = header(headers, "X-Linyan-Timestamp");
        String nonce = header(headers, "X-Linyan-Nonce");
        if (key.isBlank() || !gameId.equals(header(headers, "X-Linyan-Game-Id"))
                || raw.length > 65536 || !timestamp.matches("[0-9]{1,12}")
                || !nonce.matches("[a-zA-Z0-9_-]{1,128}")) throw unauthorized();
        long seconds = Long.parseLong(timestamp);
        long now = clock.now().getEpochSecond();
        if (seconds < now - 300 || seconds > now + 300) throw unauthorized();

        String expected;
        String given;
        if ("HMAC_SHA256".equals(mode)) {
            expected = sign(timestamp + "." + nonce + ".", raw);
            given = header(headers, "X-Linyan-Signature");
        } else if ("BEARER_KEY".equals(mode)) {
            expected = "Bearer " + key;
            given = header(headers, HttpHeaders.AUTHORIZATION);
        } else {
            throw unauthorized();
        }
        if (!MessageDigest.isEqual(expected.getBytes(UTF_8), given.getBytes(UTF_8))) throw unauthorized();

        try {
            JsonNode body = mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).readTree(raw);
            if (!gameId.equals(body.path("gameId").textValue()) || !slug.equals(body.path("slug").textValue())
                    || !body.path("timestamp").isIntegralNumber() || !body.path("timestamp").canConvertToLong()
                    || seconds != body.path("timestamp").longValue()) throw unauthorized();
            String event = body.path("event").textValue();
            if ("HANDSHAKE".equals(event) || "PLAYER_LAUNCH".equals(event)) {
                return new Push(nonce, seconds + 300, event, body.path("openId").textValue());
            }
        } catch (IOException ignored) {
            // Never include a signed payload in an error.
        }
        throw new BusinessException(400, "平台事件格式不正确");
    }

    private String sign(String prefix, byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getBytes(UTF_8), "HmacSHA256"));
            mac.update(prefix.getBytes(UTF_8));
            return "v1=" + HexFormat.of().formatHex(mac.doFinal(body));
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("平台签名服务不可用");
        }
    }

    private static String header(HttpHeaders headers, String name) {
        var values = headers.get(name);
        if (values == null || values.size() != 1) throw unauthorized();
        return values.getFirst();
    }

    static BusinessException unauthorized() {
        return new BusinessException(401, "平台认证失败");
    }
}
