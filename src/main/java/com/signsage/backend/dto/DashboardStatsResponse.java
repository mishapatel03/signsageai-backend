package com.signsage.backend.dto;

import java.util.List;
import java.util.Map;

public record DashboardStatsResponse(
        int totalDocuments,
        Map<String, Integer> byStatus,
        List<DailyCount> completedOverTime,
        SignerStats signerStats
) {
}
