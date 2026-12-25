package com.wangchen.ranking;

import java.time.Instant;
import java.util.List;

public record RankingResponse(Instant updatedAt, String type, long totalPlayers, RankingEntry myRank,
                              List<RankingEntry> entries) { }
