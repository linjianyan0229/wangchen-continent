package com.wangchen.chat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

/** A real JDK WebSocket client; preserves every frame, including unexpected ones. */
final class PhaseFourWsPeer implements WebSocket.Listener, AutoCloseable {
    private static final Duration TIMEOUT = Duration.ofSeconds(8);
    private final ObjectMapper json;
    private final LinkedBlockingQueue<JsonNode> incoming = new LinkedBlockingQueue<>();
    private final List<JsonNode> received = new ArrayList<>();
    private final StringBuilder fragments = new StringBuilder();
    private final CompletableFuture<Integer> closed = new CompletableFuture<>();
    private volatile WebSocket socket;

    private PhaseFourWsPeer(ObjectMapper json) { this.json = json; }

    static PhaseFourWsPeer connect(HttpClient client, ObjectMapper json, URI uri) throws Exception {
        var peer = new PhaseFourWsPeer(json);
        peer.socket = client.newWebSocketBuilder().connectTimeout(TIMEOUT)
                .header("Origin", "http://localhost:5173")
                .buildAsync(uri, peer).get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        return peer;
    }

    @Override
    public void onOpen(WebSocket socket) { this.socket = socket; socket.request(1); }

    @Override
    public CompletionStage<?> onText(WebSocket socket, CharSequence part, boolean last) {
        try {
            fragments.append(part);
            if (last) {
                JsonNode frame = json.readTree(fragments.toString());
                synchronized (received) { received.add(frame); }
                incoming.add(frame);
                fragments.setLength(0);
            }
        } catch (Exception failure) {
            closed.completeExceptionally(failure);
        } finally { socket.request(1); }
        return null;
    }

    @Override
    public CompletionStage<?> onClose(WebSocket socket, int status, String reason) {
        closed.complete(status); return null;
    }

    @Override
    public void onError(WebSocket socket, Throwable failure) { closed.completeExceptionally(failure); }

    void send(String type, String reqId, Object payload) throws Exception {
        send(Map.of("type", type, "reqId", reqId, "payload", payload));
    }

    void send(Object frame) throws Exception {
        socket.sendText(json.writeValueAsString(frame), true).get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
    }

    JsonNode await(Predicate<JsonNode> predicate, String description) throws Exception {
        long deadline = System.nanoTime() + TIMEOUT.toNanos();
        while (true) {
            long remaining = deadline - System.nanoTime();
            assertThat(remaining).as("Timed out waiting for %s; all frames: %s", description, frames()).isPositive();
            JsonNode frame = incoming.poll(remaining, TimeUnit.NANOSECONDS);
            assertThat(frame).as("Received %s; all frames: %s", description, frames()).isNotNull();
            if (predicate.test(frame)) return frame;
        }
    }

    JsonNode type(String type) throws Exception {
        return await(frame -> type.equals(frame.path("type").asText()), type);
    }

    JsonNode chat(String content) throws Exception {
        return await(frame -> "CHAT_MSG".equals(frame.path("type").asText())
                && content.equals(frame.path("payload").path("content").asText()), "CHAT_MSG: " + content);
    }

    JsonNode error(String reqId) throws Exception {
        return await(frame -> "ERROR".equals(frame.path("type").asText())
                && reqId.equals(frame.path("reqId").asText()), "ERROR for " + reqId);
    }

    /** PONG is an ordering barrier for frames handled on this connection, not a timing sleep. */
    void barrier() throws Exception {
        String reqId = "barrier-" + java.util.UUID.randomUUID();
        send(Map.of("type", "PING", "reqId", reqId));
        await(frame -> "PONG".equals(frame.path("type").asText())
                && reqId.equals(frame.path("reqId").asText()), "PONG barrier");
    }

    List<JsonNode> frames() { synchronized (received) { return List.copyOf(received); } }

    boolean isClosed() { return closed.isDone() || socket.isOutputClosed(); }

    void awaitClosed() throws Exception {
        assertThat(closed.get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS))
                .as("server closed the invalid session").isBetween(1000, 4999);
    }

    void awaitClosedWithCode(int code) throws Exception {
        assertThat(closed.get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)).isEqualTo(code);
    }

    @Override
    public void close() throws Exception {
        if (closed.isDone()) return;
        try {
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "test complete")
                    .get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
            closed.get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        } finally { socket.abort(); }
    }
}
