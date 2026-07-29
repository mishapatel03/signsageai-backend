package com.signsage.backend.dto;

import jakarta.validation.constraints.NotBlank;

public record AgentChatRequest(
        @NotBlank(message = "Message is required")
        String message
) {
}
