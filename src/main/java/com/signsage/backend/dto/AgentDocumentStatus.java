package com.signsage.backend.dto;

import com.signsage.backend.entity.DocumentStatus;

import java.util.List;

public record AgentDocumentStatus(
        Long id,
        String title,
        DocumentStatus status,
        List<AgentSignerStatus> signers
) {
}
