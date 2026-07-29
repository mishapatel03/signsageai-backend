package com.signsage.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
public class AnthropicClient {

    private static final Logger log = LoggerFactory.getLogger(AnthropicClient.class);

    private static final String ANTHROPIC_API_URL = "https://api.anthropic.com/v1/messages";

    private final RestTemplate restTemplate;
    private final String apiKey;
    private final String model;

    public AnthropicClient(@Value("${spring.ai.anthropic.api-key}") String apiKey,
                           @Value("${spring.ai.anthropic.chat.options.model:claude-sonnet-5}") String model) {
        this.restTemplate = new RestTemplate();
        this.apiKey = apiKey;
        this.model = model;
    }

    public String send(String systemPrompt, String userMessage, int maxTokens) {
        Map<String, Object> body = new HashMap<>();
        body.put("model", model);
        body.put("max_tokens", maxTokens);
        body.put("system", systemPrompt);
        body.put("messages", List.of(Map.of("role", "user", "content", userMessage)));

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("x-api-key", apiKey);
        headers.set("anthropic-version", "2023-06-01");

        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(body, headers);

        try {
            ResponseEntity<JsonNode> response = restTemplate.exchange(ANTHROPIC_API_URL, HttpMethod.POST, entity, JsonNode.class);
            JsonNode responseBody = response.getBody();
            String content = extractText(responseBody);
            log.info("Anthropic raw response: '{}'", content);
            if (content.isBlank() && responseBody != null) {
                log.warn("Anthropic response body: {}", responseBody.toString());
            }
            return content;
        } catch (RestClientResponseException e) {
            log.error("Anthropic API error: {}", e.getResponseBodyAsString(), e);
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Anthropic API error: " + e.getMessage(), e);
        } catch (Exception e) {
            log.error("Anthropic API call failed", e);
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Failed to call Anthropic API: " + e.getMessage(), e);
        }
    }

    private String extractText(JsonNode body) {
        if (body == null || !body.has("content") || !body.get("content").isArray()) {
            return "";
        }

        StringBuilder sb = new StringBuilder();
        for (JsonNode block : body.get("content")) {
            if (block.has("text")) {
                if (!sb.isEmpty()) {
                    sb.append("\n");
                }
                sb.append(block.get("text").asText());
            }
        }
        return sb.toString();
    }
}
