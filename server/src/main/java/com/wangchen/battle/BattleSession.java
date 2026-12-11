package com.wangchen.battle;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Map;
import java.time.Instant;
import java.util.concurrent.locks.ReentrantLock;

/** A room owns its lock; candidate state is published only after database commit. */
public final class BattleSession {
    final ReentrantLock lock = new ReentrantLock();
    final long playerId;
    long userId;
    final Map<String, Object> bundle;
    final JsonNode monster;
    ObjectNode state;
    volatile Instant lastActivity;

    BattleSession(long playerId, Map<String, Object> bundle, JsonNode monster, ObjectNode state) {
        this.playerId = playerId; this.bundle = bundle; this.monster = monster; this.state = state;
        this.lastActivity = Instant.now();
    }

    Map<String, Object> snapshot(ObjectMapper mapper) {
        return mapper.convertValue(state, new TypeReference<>() { });
    }
}
