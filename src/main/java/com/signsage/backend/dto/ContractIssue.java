package com.signsage.backend.dto;

public record ContractIssue(
        String severity,
        String title,
        String description,
        String pageReference
) {
}
