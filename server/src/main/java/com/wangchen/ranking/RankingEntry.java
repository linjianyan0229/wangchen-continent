package com.wangchen.ranking;

public record RankingEntry(long rank, long playerId, String daoName, String avatarCode,
                           String realmCode, String realmName, int realmOrder, long exp,
                           String sectName, String sectTitle, long metricValue, String metricLabel) { }
