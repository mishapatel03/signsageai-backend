package com.signsage.backend.dto;

import com.signsage.backend.entity.DocumentStatus;

import java.time.LocalDateTime;

public record DocumentResponse(
        Long id,
        String title,
        String originalFilename,
        String contentType,
        Long fileSize,
        DocumentStatus status,
        LocalDateTime createdAt
) {
}
