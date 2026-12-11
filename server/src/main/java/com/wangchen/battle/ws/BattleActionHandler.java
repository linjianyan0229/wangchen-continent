package com.wangchen.battle.ws;

import com.fasterxml.jackson.databind.JsonNode;

/** Implemented by the mainline BattleRoomManager; no HTTP/thread login context is available. */
public interface BattleActionHandler {
    /** Return an immutable/detached snapshot, or null when this player has no current battle. */
    Object current(long playerId);

    /**
     * Authorize battle ownership and atomically compare payload.expectedRevision under the battle lock,
     * apply at most one action, increment the revision, and return a detached result snapshot.
     * Reject stale revisions with BusinessException; reqId is correlation, not an idempotency key.
     */
    Object action(long playerId, JsonNode payload);

    /** Release terminal state and sessions after the final committed death frame. */
    default void afterDeathDelivered(long userId, long playerId) { }
}
