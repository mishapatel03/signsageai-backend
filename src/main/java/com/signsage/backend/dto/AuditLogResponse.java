package com.signsage.backend.dto;

import com.signsage.backend.entity.AuditAction;

import java.time.LocalDateTime;

public record AuditLogResponse(
        Long id,
        AuditAction action,
        String actor,
        String metadata,
        LocalDateTime timestamp
) {
}
