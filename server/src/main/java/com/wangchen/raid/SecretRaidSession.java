package com.wangchen.raid;

import com.fasterxml.jackson.databind.JsonNode;
import com.wangchen.common.BusinessException;

import java.util.*;

/**
 * Persisted under the team row lock. The public view omits pending commands and other players'
 * bags.
 */
public final class SecretRaidSession {
    public String raidId, regionCode, regionName, background, teamTitle;
    public long teamId, revision, roundDeadlineAt;
    public int round = 1;
    public String status = "ACTIVE", telegraph;
    public Boss boss = new Boss();
    public List<Fighter> members = new ArrayList<>();
    public List<String> roundLogs = new ArrayList<>(), effects = new ArrayList<>();
    public Map<Long, Action> commands = new LinkedHashMap<>();
    public List<Score> scores = new ArrayList<>();
    public Map<Long, Reward> rewards = new LinkedHashMap<>();
    public Map<String, JsonNode> loot = new LinkedHashMap<>();

    public static final class Boss {
        public JsonNode config;
        public int hp, maxHp, phase, weakUntil;
        public double attackBonus, weakness;
    }

    public static final class Fighter {
        public long playerId;
        public String daoName, realmName, spiritRoot, avatarCode;
        public int hp, maxHp, mp, maxMp, atk, def, spd;
        public int damage, healing, absorbed;
        public boolean revived;
        public double raidDamageBonus, thunderReduction;
        public List<Buff> buffs = new ArrayList<>();
        public List<Slot> skills = new ArrayList<>(), items = new ArrayList<>();

        public boolean alive() {
            return hp > 0;
        }

        public double contribution() {
            return damage + healing * 1.2 + absorbed;
        }
    }

    public static final class Slot {
        public JsonNode config;
        public int availableRound, quantity, used, level;

        public String code() {
            return config.path("code").asText();
        }
    }

    public static final class Buff {
        public String name;
        public long source;
        public int until, shield;
        public double reduction, attack, crit, speed, weakness;
    }

    public record Action(
            String actionType, String skillCode, String itemCode, Long targetPlayerId) {}

    public record Score(
            long playerId,
            String daoName,
            String realmName,
            int damage,
            int healing,
            int absorbed,
            double contribution,
            boolean mvp) {}

    public record Drop(String itemCode, int quantity) {}

    public record Reward(long exp, long spiritStones, List<Drop> drops) {}

    public record Settlement(List<Score> ranking, Reward reward) {}

    public record Combatant(
            long playerId,
            String daoName,
            String avatarCode,
            String realmName,
            String spiritRoot,
            int hp,
            int maxHp,
            int mp,
            int maxMp,
            int shield,
            List<Buff> buffs,
            boolean downed,
            boolean revived,
            boolean actionSubmitted,
            List<Slot> skills,
            List<Slot> items) {}

    public record Snapshot(
            String raidId,
            String regionCode,
            String regionName,
            String background,
            long revision,
            int round,
            long roundDeadlineAt,
            long serverTime,
            String status,
            Boss boss,
            List<Combatant> members,
            String telegraph,
            List<String> roundLogs,
            List<String> effects,
            Settlement settlement) {}

    public Fighter member(long player) {
        return members.stream()
                .filter(p -> p.playerId == player)
                .findFirst()
                .orElseThrow(() -> new BusinessException(403, "不在本次远征中"));
    }

    public void log(String line) {
        roundLogs.add("第" + round + "回合 · " + line);
        if (roundLogs.size() > 35) roundLogs.removeFirst();
    }

    public Snapshot snapshot(long player, long now) {
        member(player);
        var team =
                members.stream()
                        .map(
                                p ->
                                        new Combatant(
                                                p.playerId,
                                                p.daoName,
                                                p.avatarCode,
                                                p.realmName,
                                                p.spiritRoot,
                                                p.hp,
                                                p.maxHp,
                                                p.mp,
                                                p.maxMp,
                                                p.buffs.stream().mapToInt(b -> b.shield).sum(),
                                                p.buffs,
                                                !p.alive(),
                                                p.revived,
                                                commands.containsKey(p.playerId),
                                                p.playerId == player ? p.skills : List.of(),
                                                p.playerId == player ? p.items : List.of()))
                        .toList();
        return new Snapshot(
                raidId,
                regionCode,
                regionName,
                background,
                revision,
                round,
                roundDeadlineAt,
                now,
                status,
                boss,
                team,
                telegraph,
                roundLogs,
                effects,
                "ACTIVE".equals(status) ? null : new Settlement(scores, rewards.get(player)));
    }
}
