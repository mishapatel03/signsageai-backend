package com.signsage.backend.dto;

import com.signsage.backend.entity.SignerStatus;

import java.time.LocalDateTime;

public record SignerResponse(
        Long id,
        String name,
        String email,
        SignerStatus status,
        String signingToken,
        LocalDateTime createdAt,
        String changeComment,
        LocalDateTime changeRequestedAt
) {
}
