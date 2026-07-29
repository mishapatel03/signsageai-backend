package com.signsage.backend.dto;

import com.signsage.backend.entity.DocumentStatus;

import java.time.LocalDate;

public record AgentDocument(
        Long id,
        String title,
        DocumentStatus status,
        LocalDate expirationDate
) {
}
