package com.signsage.backend.dto;

import java.util.List;

public record ContractReviewResult(
        int riskScore,
        List<ContractIssue> issues,
        List<String> recommendations
) {
}
