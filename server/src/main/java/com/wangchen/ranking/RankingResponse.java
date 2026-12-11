package com.wangchen.ranking;

import java.time.Instant;
import java.util.List;

public record RankingResponse(Instant updatedAt, long totalPlayers, RankingEntry myRank,
                              List<RankingEntry> entries) { }
