package com.wangchen.battle;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wangchen.battle.ws.OnlineIdentityChanged;
import com.wangchen.battle.ws.OnlineSessionRegistry;
import com.wangchen.chat.SystemMessageService;
import com.wangchen.common.TimeProvider;
import com.wangchen.player.PlayerEntity;
import java.sql.Timestamp;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** All durable death effects share the battle action transaction. No tokens are revoked before commit. */
@Service
public class PlayerDeathService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final TimeProvider time;
    private final com.wangchen.sect.SectSupport sects;
    private final SystemMessageService messages;
    private final OnlineSessionRegistry sockets;
    private final ApplicationEventPublisher events;
    @Value("${wangchen.battle.gm-permadeath:false}") private boolean gmPermadeath;

    public PlayerDeathService(JdbcTemplate jdbc, ObjectMapper mapper, TimeProvider time,
                              SystemMessageService messages, OnlineSessionRegistry sockets,
                              ApplicationEventPublisher events, com.wangchen.sect.SectSupport sects) {
        this.sects = sects;
        this.jdbc = jdbc; this.mapper = mapper; this.time = time; this.messages = messages;
        this.sockets = sockets; this.events = events;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean deleteOnDeath(PlayerEntity player, BattleSession session, ObjectNode state) {
        if (!"DEFEAT".equals(state.path("status").asText()) || state.path("player").path("hp").asInt() > 0)
            return false;
        // The caller already holds the player row; every death locks player then user.
        var user = jdbc.queryForMap("SELECT role,registered_ip FROM users WHERE id=? FOR UPDATE", player.getUserId());
        if ("GM".equals(user.get("role")) && !gmPermadeath) return false;
        if (trySubstituteOnBattleDeath(player, session, state)) return false;
        sockets.beginDeath(player.getId());
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) sockets.cancelDeath(player.getId());
            }
        });
        String regionCode = state.path("regionCode").asText();
        String realmName = name(session, "realms", player.getRealmCode());
        String regionName = name(session, "regions", regionCode);
        String killerName = session.monster.path("name").asText();
        ObjectNode summary = mapper.createObjectNode().put("daoName", player.getDaoName())
                .put("realmCode", player.getRealmCode()).put("regionCode", regionCode)
                .put("monsterCode", session.monster.path("code").asText());
        if (user.get("registered_ip") == null) summary.putNull("registeredIp");
        else summary.put("registeredIp", user.get("registered_ip").toString());
        jdbc.update("INSERT INTO economy_logs(player_id,source_type,delta_stones,item_changes,created_at) VALUES(?,'PLAYER_DEATH',?,CAST(? AS jsonb),?)",
                player.getId(), Math.negateExact(player.getSpiritStones()), mapper.createArrayNode().add(summary).toString(), Timestamp.from(time.now()));
        messages.announce("【道消身陨】" + player.getDaoName() + "（" + realmName + "）于【" + regionName
                + "】不敌【" + killerName + "】，身死道消，归入轮回。");
        jdbc.update("UPDATE market_listings SET status='CANCELLED_DEAD', version=version+1 WHERE seller_id=? AND status='ACTIVE'", player.getId());
        jdbc.update("DELETE FROM mails WHERE receiver_id=?", player.getId());
        recordFallen(player, realmName, "BATTLE", killerName, regionName);
        sects.onDeath(player, regionName);
        jdbc.update("DELETE FROM player_items WHERE player_id=?", player.getId());
        jdbc.update("DELETE FROM player_region_progress WHERE player_id=?", player.getId());
        jdbc.update("DELETE FROM player_skills WHERE player_id=?", player.getId());
        jdbc.update("DELETE FROM players WHERE id=?", player.getId());
        jdbc.update("DELETE FROM users WHERE id=?", player.getUserId());
        state.put("accountDeleted", true);
        state.putObject("deathSummary").put("daoName", player.getDaoName()).put("realmName", realmName)
                .put("regionName", regionName).put("killerName", killerName).put("diedAt", time.now().toString());
        BattleEngine.log(state, "你身死道消，账号已删除，可再入轮回重修。");
        return true;
    }

    private boolean trySubstituteOnBattleDeath(PlayerEntity player, BattleSession session, ObjectNode state) {
        record Doll(long id, int quantity) {}
        var dolls = jdbc.query("""
                SELECT id, quantity FROM player_items WHERE player_id=? AND item_code='item_substitute_doll'
                    AND status='BAG' ORDER BY id LIMIT 1 FOR UPDATE
                """, (rs, row) -> new Doll(rs.getLong("id"), rs.getInt("quantity")), player.getId());
        if (dolls.isEmpty()) return false;
        Doll doll = dolls.getFirst();
        Timestamp now = Timestamp.from(time.now());
        int changed = doll.quantity() == 1
                ? jdbc.update("DELETE FROM player_items WHERE id=?", doll.id())
                : jdbc.update("UPDATE player_items SET quantity=quantity-1, version=version+1, updated_at=? WHERE id=?", now, doll.id());
        if (changed != 1) throw new IllegalStateException("替劫灵偶扣减失败");
        var changes = mapper.createArrayNode();
        changes.addObject().put("itemId", doll.id()).put("itemCode", "item_substitute_doll").put("quantity", -1);
        jdbc.update("""
                INSERT INTO economy_logs(player_id, source_type, delta_stones, item_changes, created_at)
                VALUES (?, 'BATTLE_SUBSTITUTE', 0, CAST(? AS jsonb), ?)
                """, player.getId(), changes.toString(), now);
        int savedHp = Math.max(1, (int) Math.ceil(player.getMaxHp() * 0.15));
        BattleEngine.unit(state, "player").put("hp", savedHp);
        state.put("accountDeleted", false).put("substituteSaved", true).put("savedHp", savedHp);
        BattleEngine.log(state, "千钧一发之际，怀中【替劫灵偶】轰然碎裂，替你挡下必死一击！气血留存 " + savedHp + "，侥幸脱险。");
        messages.announce("【替劫脱险】" + player.getDaoName() + "（" + name(session, "realms", player.getRealmCode())
                + "）于【" + name(session, "regions", state.path("regionCode").asText()) + "】不敌【"
                + session.monster.path("name").asText() + "】，幸得替劫灵偶代死，保住一命！");
        return true;
    }

    private void recordFallen(PlayerEntity player, String realm, String cause, String killer, String region) {
        jdbc.update("""
                INSERT INTO fallen_cultivators(dao_name, avatar_code, spirit_root, sect_name, sect_title,
                    realm_code, realm_name, realm_order, exp, cause_type, cause_name, region_name, died_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, player.getDaoName(), player.getAvatarCode(), player.getSpiritRoot(), player.getSectName(),
                player.getSectTitle(), player.getRealmCode(), realm, player.getRealmOrder(), player.getExp(),
                cause, killer, region, Timestamp.from(time.now()));
    }

    /** Hard permadeath path used when a high realm tribulation kills the player. */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean deleteOnTribulationDeath(PlayerEntity player, ObjectNode state, String realmName) {
        var user = jdbc.queryForMap("SELECT role,registered_ip FROM users WHERE id=? FOR UPDATE", player.getUserId());
        if ("GM".equals(user.get("role")) && !gmPermadeath) return false;
        sockets.beginDeath(player.getId());
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) sockets.cancelDeath(player.getId());
            }
            @Override public void afterCommit() {
                try { sockets.sendDeathSnapshot(player.getId(), state); }
                finally { finishDelivery(player.getUserId(), player.getId()); }
            }
        });
        ObjectNode summary = mapper.createObjectNode().put("daoName", player.getDaoName())
                .put("realmCode", player.getRealmCode()).put("cause", "TRIBULATION")
                .put("toRealmCode", state.path("toRealmCode").asText());
        if (user.get("registered_ip") == null) summary.putNull("registeredIp");
        else summary.put("registeredIp", user.get("registered_ip").toString());
        jdbc.update("INSERT INTO economy_logs(player_id,source_type,delta_stones,item_changes,created_at) VALUES(?,'PLAYER_DEATH',?,CAST(? AS jsonb),?)",
                player.getId(), Math.negateExact(player.getSpiritStones()), mapper.createArrayNode().add(summary).toString(), Timestamp.from(time.now()));
        messages.announce("【渡劫陨落】" + player.getDaoName() + "（" + realmName + "）未能渡过天劫，身死道消，归入轮回。");
        jdbc.update("UPDATE market_listings SET status='CANCELLED_DEAD',version=version+1 WHERE seller_id=? AND status='ACTIVE'", player.getId());
        jdbc.update("DELETE FROM mails WHERE receiver_id=?", player.getId());
        String tribulation = state.path("tribulationName").asText("");
        recordFallen(player, realmName, "TRIBULATION", tribulation.isBlank() ? "天雷" : tribulation, "天劫之下");
        sects.onDeath(player, "天劫之下");
        jdbc.update("DELETE FROM player_items WHERE player_id=?", player.getId());
        jdbc.update("DELETE FROM player_region_progress WHERE player_id=?", player.getId());
        jdbc.update("DELETE FROM player_skills WHERE player_id=?", player.getId());
        jdbc.update("DELETE FROM players WHERE id=?", player.getId());
        jdbc.update("DELETE FROM users WHERE id=?", player.getUserId());
        state.put("accountDeleted", true);
        state.putObject("deathSummary").put("daoName", player.getDaoName()).put("realmName", realmName)
                .put("regionName", "天劫之下").put("killerName", "天雷").put("diedAt", time.now().toString())
                .put("cause", "TRIBULATION").put("tribulationName", state.path("tribulationName").asText())
                .put("wavesSurvived", state.path("wavesSurvived").asInt()).put("totalWaves", state.path("totalWaves").asInt());
        return true;
    }

    /** Called only after the committed final snapshot has been attempted on every bound connection. */
    public void finishDelivery(long userId, long playerId) {
        try { StpUtil.logout(userId); }
        finally {
            try { events.publishEvent(new OnlineIdentityChanged(userId)); }
            finally { sockets.finishDeath(playerId); }
        }
    }

    private static String name(BattleSession session, String table, String code) {
        if (session.bundle.get(table) instanceof JsonNode rows)
            for (JsonNode row : rows) if (code.equals(row.path("code").asText())) return row.path("name").asText(code);
        return code;
    }
}
