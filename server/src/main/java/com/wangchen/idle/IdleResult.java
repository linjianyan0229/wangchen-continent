package com.wangchen.idle;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Both idle endpoints return this value inside ApiResponse.data. Rates describe
 * the resulting idle region, including the active cultivation experience bonus;
 * rewards and deltaSec describe settledRegionCode.
 * Rewards are floor(deltaSec * rate), independently for each resource and call.
 */
public record IdleResult(
        long playerId,
        long exp,
        long spiritStones,
        String idleRegionCode,
        Instant idleSettledAt,
        int stamina,
        int maxStamina,
        Instant staminaUpdatedAt,
        String settledRegionCode,
        long deltaSec,
        long maxOfflineSeconds,
        BigDecimal idleExpPerSec,
        BigDecimal idleStonesPerSec,
        Rewards rewards) {

    public record Rewards(long exp, long spiritStones) { }
}
