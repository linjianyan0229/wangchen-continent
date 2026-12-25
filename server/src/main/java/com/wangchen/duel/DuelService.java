package com.wangchen.duel;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.battle.BattleSnapshotSimulator.BattleRound;
import com.wangchen.battle.BattleSnapshotSimulator;
import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.player.PlayerAccess;
import com.wangchen.player.PlayerEntity;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DuelService {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final int DAILY_LIMIT = 20;
    private final JdbcTemplate jdbc;
    private final PlayerAccess access;
    private final BattleSnapshotSimulator battles;
    private final ObjectMapper mapper;
    private final TimeProvider time;
    public DuelService(JdbcTemplate jdbc, PlayerAccess access, BattleSnapshotSimulator battles, ObjectMapper mapper, TimeProvider time) {
        this.jdbc=jdbc; this.access=access; this.battles=battles; this.mapper=mapper; this.time=time;
    }
    public record DuelRequest(long targetPlayerId) {}
    public record DuelResult(long duelId, String challengerName, String defenderName, Long winnerId,
                             int rounds, List<BattleRound> battleLog) {}
    public record DuelLog(long duelId, long challengerId, long defenderId, String challengerName,
                          String defenderName, Long winnerId, int rounds, List<BattleRound> battleLog, Instant createdAt) {}

    @Transactional
    public DuelResult challenge(long targetPlayerId) {
        long challengerId=access.currentId();
        if (targetPlayerId<=0 || targetPlayerId==challengerId) throw new BusinessException(400,"不能与自己切磋");
        // Lock in stable order so both equipment and skills belong to the same snapshot.
        PlayerEntity first = access.lockPlayer(Math.min(challengerId, targetPlayerId));
        PlayerEntity second = access.lockPlayer(Math.max(challengerId, targetPlayerId));
        PlayerEntity challenger = challengerId < targetPlayerId ? first : second;
        PlayerEntity defender = challengerId < targetPlayerId ? second : first;
        access.requireNoBattle(challenger);
        List<Integer> statuses=jdbc.queryForList("SELECT status FROM users WHERE id=?",Integer.class,defender.getUserId());
        if(statuses.isEmpty() || statuses.getFirst()!=1) throw new BusinessException(404,"未找到对方修士");
        Instant now=time.now(); var day=now.atZone(ZONE).toLocalDate();
        var start=day.atStartOfDay(ZONE).toInstant(); var end=day.plusDays(1).atStartOfDay(ZONE).toInstant();
        Integer count=jdbc.queryForObject("SELECT COUNT(*) FROM duel_logs WHERE challenger_id=? AND created_at>=? AND created_at<?",Integer.class,
                challengerId,Timestamp.from(start),Timestamp.from(end));
        if(count!=null && count>=DAILY_LIMIT) throw new BusinessException(429,"今日发起切磋已达二十次上限");
        var replay=battles.duel(challenger,defender,25);
        Long winner=replay.winnerSide()==null?null:(replay.winnerSide()==1?challengerId:targetPlayerId);
        long id;
        try {
            id=jdbc.queryForObject("""
                    INSERT INTO duel_logs(challenger_id,defender_id,challenger_name,defender_name,winner_id,rounds,battle_log,created_at)
                    VALUES(?,?,?,?,?,?,CAST(? AS jsonb),?) RETURNING id
                    """,Long.class,challengerId,targetPlayerId,challenger.getDaoName(),defender.getDaoName(),winner,
                    replay.rounds(),mapper.writeValueAsString(replay.battleLog()),Timestamp.from(now));
        } catch(JsonProcessingException e){throw new IllegalStateException("无法保存演武战报",e);}
        return new DuelResult(id,challenger.getDaoName(),defender.getDaoName(),winner,replay.rounds(),replay.battleLog());
    }

    @Transactional(readOnly=true)
    public List<DuelLog> logs(){
        long id=access.currentId();
        return jdbc.query("""
                SELECT id,challenger_id,defender_id,challenger_name,defender_name,winner_id,rounds,battle_log::text AS battle_log,created_at
                FROM duel_logs WHERE challenger_id=? OR defender_id=? ORDER BY created_at DESC,id DESC LIMIT 20
                """,(rs,row)->new DuelLog(rs.getLong("id"),rs.getLong("challenger_id"),rs.getLong("defender_id"),
                rs.getString("challenger_name"),rs.getString("defender_name"),(Long)rs.getObject("winner_id"),rs.getInt("rounds"),
                parseLog(rs.getString("battle_log")),rs.getTimestamp("created_at").toInstant()),id,id);
    }

    private List<BattleRound> parseLog(String value) {
        try { return List.of(mapper.readValue(value, BattleRound[].class)); }
        catch (JsonProcessingException e) { throw new IllegalStateException("演武战报数据无效", e); }
    }
}
