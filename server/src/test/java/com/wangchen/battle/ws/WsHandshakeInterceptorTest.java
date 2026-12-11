package com.wangchen.battle.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.socket.WebSocketHandler;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class WsHandshakeInterceptorTest {
    private final ObjectMapper json = new ObjectMapper();
    private WsAuthenticator auth;
    private WsHandshakeInterceptor handshake;
    private final WebSocketHandler handler = mock(WebSocketHandler.class);

    @BeforeEach
    void setup() {
        auth = mock(WsAuthenticator.class);
        handshake = new WsHandshakeInterceptor(auth, json);
    }

    @Test
    void handshakeUsesTheQueryTokenAndStoresOnlyServerResolvedIdentity() throws Exception {
        WsIdentity identity = new WsIdentity("encoded+token", 7, 42);
        when(auth.authenticate("encoded+token")).thenReturn(identity);
        var attributes = new HashMap<String, Object>();
        Result result = handshake("token=encoded%2Btoken&playerId=999", attributes);
        assertThat(result.accepted).isTrue();
        assertThat(attributes).containsEntry(WsIdentity.ATTRIBUTE, identity);
        verify(auth).authenticate("encoded+token");
    }

    @Test
    void missingAndAmbiguousTokensRejectBeforeAuthenticationAndClearAnyStaleIdentity() throws Exception {
        for (String query : new String[] {null, "playerId=42", "token", "token=a&token=b"}) {
            Map<String, Object> attributes = new HashMap<>();
            attributes.put(WsIdentity.ATTRIBUTE, new WsIdentity("old", 1, 1));
            Result result = handshake(query, attributes);
            assertThat(result.accepted).isFalse();
            assertThat(result.response.getStatus()).isEqualTo(401);
            assertThat(attributes).doesNotContainKey(WsIdentity.ATTRIBUTE);
            assertThat(json.readTree(result.response.getContentAsByteArray()).path("type").asText()).isEqualTo("ERROR");
        }
        verifyNoInteractions(auth);
    }

    @Test
    void businessCodesKeepTheirHttpStatusAndJsonErrorEnvelope() throws Exception {
        int[] codes = {40100, 40300, 40400};
        int[] statuses = {401, 403, 404};
        for (int i = 0; i < codes.length; i++) {
            doThrow(new BusinessException(codes[i], "拒绝")).when(auth).authenticate("token");
            Result result = handshake("token=token", new HashMap<>());
            assertThat(result.accepted).isFalse();
            assertThat(result.response.getStatus()).isEqualTo(statuses[i]);
            assertThat(result.response.getHeader("Cache-Control")).isEqualTo("no-store");
            JsonNode error = json.readTree(result.response.getContentAsByteArray());
            assertThat(error.path("payload").path("code").asInt()).isEqualTo(codes[i]);
            assertThat(error.path("reqId").isNull()).isTrue();
            assertThat(error.path("payload").path("reqId").isNull()).isTrue();
        }
    }

    @Test
    void backendFailureRejectsWithoutLeakingSensitiveDetails() throws Exception {
        when(auth.authenticate("token")).thenThrow(new IllegalStateException("password token SQL"));
        Result result = handshake("token=token", new HashMap<>());
        assertThat(result.accepted).isFalse();
        assertThat(result.response.getStatus()).isEqualTo(500);
        String body = result.response.getContentAsString();
        assertThat(body).contains("50000").doesNotContain("password", "token SQL");
    }

    private Result handshake(String query, Map<String, Object> attributes) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/ws/game");
        request.setQueryString(query);
        MockHttpServletResponse response = new MockHttpServletResponse();
        boolean accepted = handshake.beforeHandshake(new ServletServerHttpRequest(request),
                new ServletServerHttpResponse(response), handler, attributes);
        return new Result(accepted, response);
    }

    private record Result(boolean accepted, MockHttpServletResponse response) {}
}
