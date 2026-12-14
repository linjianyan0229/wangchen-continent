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
