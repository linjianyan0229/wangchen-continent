package com.wangchen.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class LinyanClientTest {
    private final RestClient.Builder builder = RestClient.builder().baseUrl("https://example.invalid/");
    private final MockRestServiceServer platform = MockRestServiceServer.bindTo(builder).build();
    private final String key = UUID.randomUUID().toString();

    @Test
    void noCredentialsKeepsTheIntegrationOffline() {
        var client = new LinyanClient(builder.build(), "", "star-wangcheng", "");
        client.verify();
        assertThatThrownBy(client::gameId).isInstanceOf(BusinessException.class);
        platform.verify();
    }

    @Test
    void verifyDoesNotTrustAnotherGameOrRedirects() {
        platform.expect(requestTo("https://example.invalid/provider/verify")).andRespond(withSuccess(
                "{\"ok\":true,\"platformGameId\":\"another\",\"slug\":\"star-wangcheng\"}", MediaType.APPLICATION_JSON));
        platform.expect(requestTo("https://example.invalid/provider/verify")).andRespond(withStatus(HttpStatus.FOUND));
        var client = new LinyanClient(builder.build(), "game", "star-wangcheng", key);
        client.verify();
        assertThatThrownBy(client::gameId).isInstanceOf(BusinessException.class);
        client.verify();
        assertThatThrownBy(client::gameId).isInstanceOf(BusinessException.class);
        platform.verify();
    }

    @Test
    void bearerRequiresExplicitModeAndMatchingSignedEventFields() {
        var time = new TimeProvider(Clock.fixed(Instant.ofEpochSecond(1800000000), ZoneOffset.UTC));
        var headers = new HttpHeaders();
        headers.setBearerAuth(key);
        headers.set("X-Linyan-Game-Id", "game");
        headers.set("X-Linyan-Nonce", UUID.randomUUID().toString());
        headers.set("X-Linyan-Timestamp", "1800000000");
        byte[] body = """
                {"event":"HANDSHAKE","slug":"star-wangcheng","gameId":"game","timestamp":1800000000}
                """.getBytes(UTF_8);
        var bearer = new LinyanPushVerifier(new ObjectMapper(), time, "BEARER_KEY", key);
        var hmac = new LinyanPushVerifier(new ObjectMapper(), time, "HMAC_SHA256", key);
        assertThat(bearer.verify(headers, body, "game", "star-wangcheng").event()).isEqualTo("HANDSHAKE");
        assertThatThrownBy(() -> hmac.verify(headers, body, "game", "star-wangcheng")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> bearer.verify(headers, body, "game", "other")).isInstanceOf(BusinessException.class);
        headers.set("X-Linyan-Timestamp", "1800000001");
        assertThatThrownBy(() -> bearer.verify(headers, body, "game", "star-wangcheng")).isInstanceOf(BusinessException.class);
    }
}
