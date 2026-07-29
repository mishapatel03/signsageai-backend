package com.signsage.backend.dto;

import java.util.List;

public record AgentChatResponse(
        String response,
        List<String> toolsUsed
) {
}
