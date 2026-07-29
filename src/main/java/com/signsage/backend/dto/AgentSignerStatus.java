package com.signsage.backend.dto;

import com.signsage.backend.entity.SignerStatus;

public record AgentSignerStatus(
        Long id,
        String name,
        String email,
        SignerStatus status
) {
}
