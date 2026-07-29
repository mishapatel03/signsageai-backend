package com.signsage.backend.dto;

import com.signsage.backend.entity.DocumentStatus;

import java.time.LocalDateTime;

public record DocumentVersionResponse(
        Long id,
        String title,
        DocumentStatus status,
        int versionNumber,
        Long originalDocumentId,
        LocalDateTime createdAt
) {
}
