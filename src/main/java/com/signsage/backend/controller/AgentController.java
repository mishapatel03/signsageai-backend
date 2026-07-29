package com.signsage.backend.controller;

import com.signsage.backend.dto.AgentChatRequest;
import com.signsage.backend.dto.AgentChatResponse;
import com.signsage.backend.dto.AgentMessageResponse;
import com.signsage.backend.security.UserPrincipal;
import com.signsage.backend.service.AgentChatService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/agent")
public class AgentController {

    private final AgentChatService agentChatService;

    public AgentController(AgentChatService agentChatService) {
        this.agentChatService = agentChatService;
    }

    @PostMapping("/chat")
    public ResponseEntity<AgentChatResponse> chat(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody AgentChatRequest request) {
        return ResponseEntity.ok(agentChatService.chat(principal.getUser(), request.message()));
    }

    @GetMapping("/messages")
    public ResponseEntity<List<AgentMessageResponse>> getMessages(
            @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.ok(agentChatService.getHistory(principal.getUser()));
    }

    @DeleteMapping("/messages")
    public ResponseEntity<Void> clearMessages(
            @AuthenticationPrincipal UserPrincipal principal) {
        agentChatService.clearHistory(principal.getUser());
        return ResponseEntity.noContent().build();
    }
}
