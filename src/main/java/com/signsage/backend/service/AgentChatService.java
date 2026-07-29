package com.signsage.backend.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.signsage.backend.dto.AgentChatResponse;
import com.signsage.backend.dto.AgentMessageResponse;
import com.signsage.backend.entity.AgentMessage;
import com.signsage.backend.entity.AgentMessageRole;
import com.signsage.backend.entity.User;
import com.signsage.backend.logging.LoggingToolCallback;
import com.signsage.backend.repository.AgentMessageRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ChatClient.CallResponseSpec;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

@Service
@Transactional
public class AgentChatService {

    private static final Logger log = LoggerFactory.getLogger(AgentChatService.class);

    private static final String SYSTEM_PROMPT = """
            You are SignSage Agent, a helpful assistant that can manage and answer questions about the user's documents and signers.
            You have access to a set of tools. Use them whenever needed to answer the user's message or perform an action.
            You may need to call multiple tools in sequence to complete a request.
            When listing documents, be concise and group by status when useful.
            When a tool returns an error, explain it clearly and do not make up information.
            Always return the final answer as plain, natural language.
            """;

    private final ChatClient chatClient;
    private final AgentToolContext agentToolContext;
    private final AgentMessageRepository agentMessageRepository;
    private final ObjectMapper objectMapper;

    public AgentChatService(ChatModel chatModel,
                            SignSageAgentTools signSageAgentTools,
                            AgentToolContext agentToolContext,
                            AgentMessageRepository agentMessageRepository,
                            ObjectMapper objectMapper) {
        this.agentToolContext = agentToolContext;
        this.agentMessageRepository = agentMessageRepository;
        this.objectMapper = objectMapper;

        MethodToolCallbackProvider toolCallbackProvider = MethodToolCallbackProvider.builder()
                .toolObjects(signSageAgentTools)
                .build();

        ToolCallback[] loggingCallbacks = Arrays.stream(toolCallbackProvider.getToolCallbacks())
                .map(LoggingToolCallback::new)
                .toArray(ToolCallback[]::new);

        this.chatClient = ChatClient.builder(chatModel)
                .defaultOptions(AnthropicChatOptions.builder().maxTokens(8192))
                .defaultTools(loggingCallbacks)
                .defaultSystem(SYSTEM_PROMPT)
                .build();
    }

    public AgentChatResponse chat(User user, String message) {
        agentToolContext.start();

        try {
            log.info("Agent chat request: userId={}, message={}", user.getId(), message);

            List<Message> history = buildHistory(user);
            CallResponseSpec callResponse = chatClient.prompt()
                    .messages(history)
                    .user(message)
                    .call();

            ChatClientResponse clientResponse = callResponse.chatClientResponse();
            ChatResponse chatResponse = clientResponse.chatResponse();
            logChatResponse(chatResponse);

            String content = extractAssistantContent(chatResponse);
            log.info("Extracted assistant content: blank={}, length={}", (content == null || content.isBlank()), (content != null ? content.length() : 0));

            if (content == null || content.isBlank()) {
                List<String> toolsUsed = agentToolContext.getToolsUsed();
                log.warn("ChatClient returned blank final content. toolsUsed={}", toolsUsed);
                content = "I wasn't able to find a clear answer to that — could you rephrase or specify which document you mean?";
            }

            List<String> toolsUsed = agentToolContext.getToolsUsed();
            persistConversationTurn(user, message, content, toolsUsed);
            return new AgentChatResponse(content, toolsUsed);
        } catch (ResponseStatusException e) {
            log.error("Agent chat returned ResponseStatusException: {}", e.getMessage(), e);
            throw e;
        } catch (Exception e) {
            log.error("Agent chat failed", e);
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Agent chat failed: " + e.getMessage(), e);
        } finally {
            agentToolContext.clear();
        }
    }

    public List<AgentMessageResponse> getHistory(User user) {
        List<AgentMessage> messages = agentMessageRepository.findByUserIdOrderByCreatedAtAsc(user.getId());
        List<AgentMessageResponse> result = new ArrayList<>(messages.size());
        for (AgentMessage message : messages) {
            result.add(mapToResponse(message));
        }
        return result;
    }

    public void clearHistory(User user) {
        agentMessageRepository.deleteByUserId(user.getId());
    }

    private List<Message> buildHistory(User user) {
        List<AgentMessage> recent = agentMessageRepository.findTop20ByUserIdOrderByCreatedAtDesc(user.getId());
        List<Message> history = new ArrayList<>(recent.size());
        for (int i = recent.size() - 1; i >= 0; i--) {
            AgentMessage message = recent.get(i);
            if (message.getRole() == AgentMessageRole.USER) {
                history.add(new UserMessage(message.getContent()));
            } else {
                history.add(new AssistantMessage(message.getContent()));
            }
        }
        return history;
    }

    private void persistConversationTurn(User user, String userMessage, String assistantContent, List<String> toolsUsed) throws JsonProcessingException {
        AgentMessage userMsg = AgentMessage.builder()
                .user(user)
                .role(AgentMessageRole.USER)
                .content(userMessage)
                .build();
        agentMessageRepository.save(userMsg);

        String toolsJson = objectMapper.writeValueAsString(toolsUsed != null ? toolsUsed : Collections.emptyList());
        AgentMessage assistantMsg = AgentMessage.builder()
                .user(user)
                .role(AgentMessageRole.ASSISTANT)
                .content(assistantContent)
                .toolsInvoked(toolsJson)
                .build();
        agentMessageRepository.save(assistantMsg);
    }

    private AgentMessageResponse mapToResponse(AgentMessage message) {
        List<String> tools = new ArrayList<>();
        if (message.getToolsInvoked() != null && !message.getToolsInvoked().isBlank()) {
            try {
                tools = objectMapper.readValue(message.getToolsInvoked(), new TypeReference<>() {});
            } catch (Exception e) {
                log.warn("Failed to parse toolsInvoked JSON for message id={}", message.getId(), e);
            }
        }
        return new AgentMessageResponse(
                message.getId(),
                message.getRole().name(),
                message.getContent(),
                tools,
                message.getCreatedAt()
        );
    }

    private String extractAssistantContent(ChatResponse chatResponse) {
        if (chatResponse == null || chatResponse.getResults() == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (Generation gen : chatResponse.getResults()) {
            String text = gen.getOutput().getText();
            if (text != null && !text.isBlank()) {
                if (!sb.isEmpty()) {
                    sb.append(" ");
                }
                sb.append(text.strip());
            }
        }
        return sb.isEmpty() ? null : sb.toString();
    }

    private void logChatResponse(ChatResponse chatResponse) {
        if (chatResponse == null) {
            log.warn("ChatClient returned null ChatResponse");
            return;
        }

        log.info("ChatResponse hasToolCalls={}, resultCount={}", chatResponse.hasToolCalls(), chatResponse.getResults().size());

        for (int i = 0; i < chatResponse.getResults().size(); i++) {
            Generation gen = chatResponse.getResults().get(i);
            AssistantMessage output = gen.getOutput();
            boolean textPresent = output.getText() != null && !output.getText().isBlank();
            log.info("Generation {}: textPresent={}, hasToolCalls={}, toolCallCount={}",
                    i,
                    textPresent,
                    output.hasToolCalls(),
                    output.getToolCalls().size());

            for (AssistantMessage.ToolCall toolCall : output.getToolCalls()) {
                log.info("Tool call requested by model: id={}, name={}, arguments={}",
                        toolCall.id(), toolCall.name(), toolCall.arguments());
            }

            var metadata = gen.getMetadata();
            if (metadata != null) {
                log.info("Generation {} finishReason={}", i, metadata.getFinishReason());
            }
        }
    }
}
