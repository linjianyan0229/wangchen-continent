package com.wangchen.gm;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.moderation.ContentModerationService;
import com.wangchen.moderation.ModerationScene;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.item.ItemGrantService;
import com.wangchen.idle.StaminaRecovery;
import com.wangchen.idle.StaminaSettings;
import com.wangchen.player.PlayerAccess;
import com.wangchen.player.PlayerEntity;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GmService {
    private final ContentModerationService moderation;
    private static final Logger log = LoggerFactory.getLogger(GmService.class);
    private static final long MAX_RESOURCE_GRANT = 1_000_000_000L;
    private final JdbcTemplate jdbc;
    private final PlayerAccess players;
    private final ItemGrantService items;
    private final GameDataRegistry registry;
    private final ObjectMapper mapper;
    private final TimeProvider time;
    private final StaminaSettings staminaSettings;

    public GmService(JdbcTemplate jdbc, PlayerAccess players, ItemGrantService items,
                     GameDataRegistry registry, ObjectMapper mapper, TimeProvider time) {
        this(jdbc, players, items, registry, mapper, time, new StaminaSettings(StaminaRecovery.SECONDS_PER_POINT));
    }

    public GmService(JdbcTemplate jdbc, PlayerAccess players, ItemGrantService items,
                     GameDataRegistry registry, ObjectMapper mapper, TimeProvider time, StaminaSettings staminaSettings) {
        this(jdbc, players, items, registry, mapper, time, staminaSettings,
                new ContentModerationService(jdbc, time));
    }

    @Autowired
    public GmService(JdbcTemplate jdbc, PlayerAccess players, ItemGrantService items,
                     GameDataRegistry registry, ObjectMapper mapper, TimeProvider time, StaminaSettings staminaSettings,
                     ContentModerationService moderation) {
        this.moderation = moderation;
        this.jdbc = jdbc;
        this.players = players;
        this.items = items;
        this.registry = registry;
        this.mapper = mapper;
        this.time = time;
        this.staminaSettings = staminaSettings;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> grant(GmGrantRequest request) {
        long actorUserId = requireGm();
        validate(request);
        PlayerEntity player = players.lockPlayer(request.playerId());
        players.requireNoBattle(player);
        Instant now = time.now();
        long expDelta = orZero(request.exp());
        long stonesDelta = orZero(request.spiritStones());
        long exp;
        long stones;
        try {
            exp = Math.addExact(player.getExp(), expDelta);
            stones = Math.addExact(player.getSpiritStones(), stonesDelta);
        } catch (ArithmeticException error) {
            throw new BusinessException(409, "资源数值超出上限");
        }
        var recovery = request.stamina() == null ? new StaminaRecovery.Recovery(player.getStamina(), player.getStaminaUpdatedAt())
                : staminaSettings.recover(player.getStamina(), player.getMaxStamina(), player.getStaminaUpdatedAt(), now);
        int stamina = request.stamina() == null ? recovery.stamina()
                : (int) Math.min(player.getMaxStamina(), (long) recovery.stamina() + request.stamina());
        Instant staminaUpdatedAt = request.stamina() != null && stamina == player.getMaxStamina()
                ? now : recovery.updatedAt();
        int quantity = request.quantity() == null ? 1 : request.quantity();
        List<Map<String, Object>> changes = new ArrayList<>();
        changes.add(Map.of("actorUserId", actorUserId, "resources", Map.of(
                "exp", expDelta, "spiritStones", stonesDelta, "stamina", stamina - recovery.stamina(),
                "staminaRecovered", recovery.stamina() - player.getStamina())));
        if (request.itemCode() != null) {
            changes.add(Map.of("itemCode", request.itemCode(), "quantity", quantity));
        }
        try {
            int updated = jdbc.update("""
                    UPDATE players SET exp = ?, spirit_stones = ?, stamina = ?,
                        stamina_updated_at = ?, version = version + 1
                    WHERE id = ? AND user_id = ?
                    """, exp, stones, stamina, Timestamp.from(staminaUpdatedAt), player.getId(), player.getUserId());
            if (updated != 1) throw new BusinessException(409, "目标角色已变化，请重试");
            if (request.itemCode() != null) items.grant(player.getId(), request.itemCode(), quantity, now);
            jdbc.update("""
                    INSERT INTO economy_logs (player_id, source_type, delta_stones, item_changes, created_at)
                    VALUES (?, 'GM', ?, CAST(? AS jsonb), ?)
                    """, player.getId(), stonesDelta, json(changes), Timestamp.from(now));
        } catch (DataIntegrityViolationException error) {
            throw new BusinessException(409, "资源或物品超出上限，或目标数据发生冲突");
        }
        return Map.of("message", "发放成功", "playerId", player.getId());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> playerSect(GmPlayerSectRequest request) {
        long actorUserId = requireGm();
        if (request == null || request.playerId() <= 0) throw new BusinessException(400, "请选择有效角色");
        String sectName = sectText(request.sectName(), PlayerEntity.DEFAULT_SECT_NAME, 16, "宗门");
        String sectTitle = sectText(request.sectTitle(), PlayerEntity.DEFAULT_SECT_TITLE, 12, "身份");
        moderation.check(actorUserId, null, ModerationScene.GM_SECT_NAME, sectName);
        moderation.check(actorUserId, null, ModerationScene.GM_SECT_TITLE, sectTitle);
        PlayerEntity player = players.lockPlayer(request.playerId());
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT alchemy_rank <> 'NONE' OR EXISTS (SELECT 1 FROM sect_members WHERE player_id=players.id)
                FROM players WHERE id=?
                """, Boolean.class, player.getId())))
            throw new BusinessException(409, "此身份由宗门或丹道资质维护，无法直接覆盖");
        Instant now = time.now();
        String audit = json(List.of(Map.of("actorUserId", actorUserId, "action", "PLAYER_SECT",
                "before", Map.of("sectName", player.getSectName(), "sectTitle", player.getSectTitle()),
                "after", Map.of("sectName", sectName, "sectTitle", sectTitle))));
        int changed = jdbc.update("""
                UPDATE players SET sect_name = ?, sect_title = ?, version = version + 1
                WHERE id = ? AND user_id = ?
                """, sectName, sectTitle, player.getId(), player.getUserId());
        if (changed != 1) throw new BusinessException(409, "目标角色已变化，请重试");
        jdbc.update("""
                INSERT INTO economy_logs (player_id, source_type, delta_stones, item_changes, created_at)
                VALUES (?, 'GM', 0, CAST(? AS jsonb), ?)
                """, player.getId(), audit, Timestamp.from(now));
        return Map.of("message", "宗门身份已更新", "playerId", player.getId(),
                "sectName", sectName, "sectTitle", sectTitle);
    }

    private static String sectText(String supplied, String fallback, int maximum, String label) {
        String value = supplied == null ? "" : supplied.strip();
        if (value.isEmpty()) return fallback;
        if (value.codePointCount(0, value.length()) > maximum
                || value.codePoints().anyMatch(code -> Character.isISOControl(code)
                    || Character.getType(code) == Character.SURROGATE)) {
            throw new BusinessException(400, label + "须为 1 至 " + maximum + " 个字符，且不能包含控制字符");
        }
        return value;
    }

    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> reload() {
        long actorUserId = requireGm();
        try {
            String versionHash = moderation.reloadWith(registry::reload);
            log.info("GM 配置重载：actorUserId={} versionHash={}", actorUserId, versionHash);
            return Map.of("versionHash", versionHash);
        } catch (IllegalStateException | IllegalArgumentException error) {
            log.warn("GM 配置重载失败：actorUserId={}，保留既有快照", actorUserId, error);
            throw new BusinessException(400, "游戏配置校验失败，已保留既有配置");
        }
    }

    private long requireGm() {
        long userId = StpUtil.getLoginIdAsLong();
        // Session/localStorage roles are display hints; authorization always reads users afresh.
        List<Map<String, Object>> accounts = jdbc.queryForList(
                "SELECT status, role FROM users WHERE id = ?", userId);
        if (accounts.isEmpty()) throw new BusinessException(401, "账号不存在，请重新登录");
        Map<String, Object> account = accounts.getFirst();
        if (!(account.get("status") instanceof Number status) || status.intValue() != 1) {
            throw new BusinessException(403, "账号已停用");
        }
        if (!"GM".equals(account.get("role"))) throw new BusinessException(403, "仅 GM 可执行此操作");
        return userId;
    }

    private void validate(GmGrantRequest request) {
        if (request == null || request.playerId() <= 0) throw new BusinessException(400, "请选择有效角色");
        if (invalidResource(request.exp()) || invalidResource(request.spiritStones())
                || (request.stamina() != null && request.stamina() < 0)) {
            throw new BusinessException(400, "资源增量须为非负整数，修为与灵石每次不超过 10 亿");
        }
        if (request.quantity() != null && (request.quantity() < 1 || request.quantity() > 100)) {
            throw new BusinessException(400, "物品数量须为 1 至 100");
        }
        if (request.itemCode() == null) {
            if (request.quantity() != null) throw new BusinessException(400, "物品数量必须同时指定 itemCode");
        } else {
            if (request.itemCode().isBlank() || request.itemCode().length() > 64) {
                throw new BusinessException(400, "请选择有效物品");
            }
            registry.require("items", request.itemCode());
        }
        if (orZero(request.exp()) == 0 && orZero(request.spiritStones()) == 0
                && (request.stamina() == null || request.stamina() == 0) && request.itemCode() == null) {
            throw new BusinessException(400, "请至少提供一项正资源增量或有效物品");
        }
    }

    private static boolean invalidResource(Long value) {
        return value != null && (value < 0 || value > MAX_RESOURCE_GRANT);
    }

    private static long orZero(Long value) { return value == null ? 0 : value; }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("无法生成 GM 审计记录", error);
        }
    }
}
