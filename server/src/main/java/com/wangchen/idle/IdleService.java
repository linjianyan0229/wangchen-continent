package com.wangchen.idle;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.player.PlayerEntity;
import com.wangchen.player.PlayerMapper;
import com.wangchen.skill.CultivationEffects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Service
public class IdleService {
    public static final long MAX_OFFLINE_SECONDS = 43_200;

    private final PlayerMapper playerMapper;
    private final JdbcTemplate jdbc;
    private final GameDataRegistry gameData;
    private final TimeProvider timeProvider;
    private final CultivationEffects cultivationEffects;
    private final StaminaSettings staminaSettings;

    public IdleService(PlayerMapper playerMapper, JdbcTemplate jdbc,
                       GameDataRegistry gameData, TimeProvider timeProvider) {
        this(playerMapper, jdbc, gameData, timeProvider, new CultivationEffects(jdbc, gameData));
    }

    public IdleService(PlayerMapper playerMapper, JdbcTemplate jdbc,
                       GameDataRegistry gameData, TimeProvider timeProvider,
                       CultivationEffects cultivationEffects) {
        this(playerMapper, jdbc, gameData, timeProvider, cultivationEffects,
                new StaminaSettings(StaminaRecovery.SECONDS_PER_POINT));
    }

    @Autowired
    public IdleService(PlayerMapper playerMapper, JdbcTemplate jdbc,
                       GameDataRegistry gameData, TimeProvider timeProvider,
                       CultivationEffects cultivationEffects, StaminaSettings staminaSettings) {
        this.playerMapper = playerMapper;
        this.jdbc = jdbc;
        this.gameData = gameData;
        this.timeProvider = timeProvider;
        this.cultivationEffects = cultivationEffects;
        this.staminaSettings = staminaSettings;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public IdleResult settle() {
        PlayerEntity player = lockCurrentPlayer();
        // Sample after acquiring the lock, including time spent waiting for it.
        Instant now = timeProvider.now();
        JsonNode region = gameData.require("regions", player.getIdleRegionCode());
        return settleAndSave(player, region, region, now);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public IdleResult switchRegion(String suppliedRegionCode) {
        if (suppliedRegionCode == null || suppliedRegionCode.isBlank()
                || suppliedRegionCode.length() > 64) {
            throw new BusinessException(400, "请选择有效的挂机地区");
        }
        String regionCode = suppliedRegionCode.strip();
        PlayerEntity player = lockCurrentPlayer();
        Instant now = timeProvider.now();
        JsonNode target = gameData.require("regions", regionCode);
        if (!"OPEN_WORLD".equals(target.path("type").asText())) {
            throw new BusinessException(400, "秘境不能作为挂机地区");
        }
        if (player.getRealmOrder() < target.path("requiredRealmOrder").asInt()) {
            throw new BusinessException(403, "境界不足，挂机地区尚未解锁");
        }
        JsonNode oldRegion = gameData.require("regions", player.getIdleRegionCode());
        return settleAndSave(player, oldRegion, target, now);
    }

    private PlayerEntity lockCurrentPlayer() {
        long userId = StpUtil.getLoginIdAsLong();
        List<Integer> statuses = jdbc.queryForList(
                "SELECT status FROM users WHERE id = ?", Integer.class, userId);
        if (statuses.isEmpty()) {
            throw new BusinessException(401, "账号不存在，请重新登录");
        }
        if (!Integer.valueOf(1).equals(statuses.getFirst())) {
            throw new BusinessException(403, "账号已停用");
        }
        PlayerEntity identity = playerMapper.selectByUserId(userId);
        if (identity == null) {
            throw new BusinessException(404, "尚未创建角色");
        }
        // Read fresh values after locking by player ID; the mapper read is only
        // used to resolve identity and must never supply settlement balances.
        List<PlayerEntity> locked = jdbc.query("""
                SELECT id, user_id, realm_order, exp, spirit_stones, stamina,
                       max_stamina, stamina_updated_at, idle_region_code, idle_settled_at,
                       idle_exp_remainder, idle_stones_remainder,
                       exp_buff_started_at, exp_buff_until, exp_buff_ratio, flags->>'activeTribulationId' AS tribulation
                FROM players WHERE id = ? AND user_id = ? FOR UPDATE
                """, (rs, row) -> {
            PlayerEntity player = new PlayerEntity();
            if (rs.getString("tribulation") != null)
                throw new BusinessException(409, "渡雷劫进行中，请先结束天劫");
            player.setId(rs.getLong("id"));
            player.setUserId(rs.getLong("user_id"));
            player.setRealmOrder(rs.getInt("realm_order"));
            player.setExp(rs.getLong("exp"));
            player.setSpiritStones(rs.getLong("spirit_stones"));
            player.setStamina(rs.getInt("stamina"));
            player.setMaxStamina(rs.getInt("max_stamina"));
            player.setStaminaUpdatedAt(rs.getTimestamp("stamina_updated_at").toInstant());
            player.setIdleRegionCode(rs.getString("idle_region_code"));
            player.setIdleSettledAt(rs.getTimestamp("idle_settled_at").toInstant());
            player.setIdleExpRemainder(rs.getBigDecimal("idle_exp_remainder"));
            player.setIdleStonesRemainder(rs.getBigDecimal("idle_stones_remainder"));
            Timestamp buffUntil = rs.getTimestamp("exp_buff_until");
            Timestamp buffStartedAt = rs.getTimestamp("exp_buff_started_at");
            player.setExpBuffStartedAt(buffStartedAt == null ? null : buffStartedAt.toInstant());
            player.setExpBuffUntil(buffUntil == null ? null : buffUntil.toInstant());
            player.setExpBuffRatio(rs.getBigDecimal("exp_buff_ratio"));
            return player;
        }, identity.getId(), userId);
        if (locked.isEmpty()) {
            throw new BusinessException(404, "角色不存在");
        }
        return locked.getFirst();
    }

    private IdleResult settleAndSave(PlayerEntity player, JsonNode oldRegion,
                                     JsonNode nextRegion, Instant now) {
        if (now.isBefore(player.getIdleSettledAt())) {
            throw new BusinessException(409, "服务时间早于上次结算，请稍后重试");
        }
        com.wangchen.player.Vitals.settle(jdbc, player.getId(), now);
        long deltaSec = Math.min(Duration.between(player.getIdleSettledAt(), now).getSeconds(),
                MAX_OFFLINE_SECONDS);
        BigDecimal expMultiplier = cultivationEffects.idleExpMultiplier(player.getId());
        SettlementReward expReward;
        SettlementReward stonesReward;
        long exp;
        long stones;
        try {
            long boostedSeconds = 0;
            Instant buffStartedAt = player.getExpBuffStartedAt();
            Instant buffUntil = player.getExpBuffUntil();
            if (buffStartedAt != null && buffUntil != null && player.getExpBuffRatio() != null
                    && player.getExpBuffRatio().signum() > 0 && buffUntil.isAfter(buffStartedAt)) {
                Instant settlementStart = now.minusSeconds(deltaSec);
                Instant overlapStart = settlementStart.isAfter(buffStartedAt) ? settlementStart : buffStartedAt;
                Instant overlapEnd = now.isBefore(buffUntil) ? now : buffUntil;
                if (overlapEnd.isAfter(overlapStart)) boostedSeconds = Math.min(deltaSec, Duration.between(overlapStart, overlapEnd).getSeconds());
            }
            BigDecimal baseRate = oldRegion.path("idleExpPerSec").decimalValue().multiply(expMultiplier);
            BigDecimal weightedSeconds = BigDecimal.valueOf(deltaSec);
            if (boostedSeconds > 0) weightedSeconds = weightedSeconds.add(player.getExpBuffRatio().multiply(BigDecimal.valueOf(boostedSeconds)));
            expReward = reward(baseRate, weightedSeconds, player.getIdleExpRemainder());
            stonesReward = reward(oldRegion.path("idleStonesPerSec").decimalValue(), BigDecimal.valueOf(deltaSec),
                    player.getIdleStonesRemainder());
            exp = Math.addExact(player.getExp(), expReward.whole());
            stones = Math.addExact(player.getSpiritStones(), stonesReward.whole());
        } catch (ArithmeticException error) {
            throw new BusinessException(409, "资源数值超出上限");
        }
        StaminaRecovery.Recovery stamina = staminaSettings.recover(player.getStamina(),
                player.getMaxStamina(), player.getStaminaUpdatedAt(), now);
        String nextRegionCode = nextRegion.path("code").asText();
        // One write stores old-region rewards and the next region atomically.
        // Advancing all the way to now discards time beyond the offline cap.
        int updated = jdbc.update("""
                UPDATE players SET exp = ?, spirit_stones = ?, idle_region_code = ?,
                    idle_settled_at = ?, stamina = ?, stamina_updated_at = ?,
                    idle_exp_remainder = ?, idle_stones_remainder = ?, version = version + 1
                WHERE id = ? AND user_id = ?
                """, exp, stones, nextRegionCode, Timestamp.from(now), stamina.stamina(),
                Timestamp.from(stamina.updatedAt()), expReward.remainder(), stonesReward.remainder(),
                player.getId(), player.getUserId());
        if (updated != 1) {
            throw new BusinessException(409, "角色状态发生变化，请重试");
        }
        if (expReward.whole() > 0 || stonesReward.whole() > 0) {
            jdbc.update("""
                    INSERT INTO economy_logs (player_id, source_type, delta_stones, item_changes, created_at)
                    VALUES (?, 'IDLE', ?, '[]'::jsonb, ?)
                    """, player.getId(), stonesReward.whole(), Timestamp.from(now));
        }
        return new IdleResult(player.getId(), exp, stones, nextRegionCode, now,
                stamina.stamina(), player.getMaxStamina(), stamina.updatedAt(),
                player.getIdleRegionCode(), deltaSec, MAX_OFFLINE_SECONDS,
                nextRegion.path("idleExpPerSec").decimalValue().multiply(expMultiplier),
                nextRegion.path("idleStonesPerSec").decimalValue(),
                expReward.remainder(), stonesReward.remainder(),
                new IdleResult.Rewards(expReward.whole(), stonesReward.whole()));
    }

    private static SettlementReward reward(BigDecimal rate, BigDecimal seconds, BigDecimal remainder) {
        BigDecimal total = rate.multiply(seconds).add(remainder);
        BigDecimal whole = total.setScale(0, RoundingMode.FLOOR);
        return new SettlementReward(whole.longValueExact(), total.subtract(whole));
    }

    private record SettlementReward(long whole, BigDecimal remainder) {}
}
