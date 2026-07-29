package com.signsage.backend.dto;

import java.time.LocalDateTime;
import java.util.List;

public record AgentMessageResponse(
        Long id,
        String role,
        String content,
        List<String> toolsInvoked,
        LocalDateTime createdAt
) {
}
