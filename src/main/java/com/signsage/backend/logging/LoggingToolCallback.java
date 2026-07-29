package com.signsage.backend.logging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;

import java.util.Map;

public class LoggingToolCallback implements ToolCallback {

    private static final Logger log = LoggerFactory.getLogger(LoggingToolCallback.class);

    private final ToolCallback delegate;

    public LoggingToolCallback(ToolCallback delegate) {
        this.delegate = delegate;
    }

    @Override
    public ToolDefinition getToolDefinition() {
        return delegate.getToolDefinition();
    }

    @Override
    public ToolMetadata getToolMetadata() {
        return delegate.getToolMetadata();
    }

    @Override
    public String call(String toolInput) {
        return call(toolInput, new ToolContext(Map.of()));
    }

    @Override
    public String call(String toolInput, ToolContext toolContext) {
        String toolName = getToolDefinition().name();
        Map<String, Object> context = toolContext != null ? toolContext.getContext() : Map.of();
        log.info("Tool call started: name={}, arguments={}, context={}", toolName, toolInput, context);
        try {
            String result = delegate.call(toolInput, toolContext);
            log.info("Tool call succeeded: name={}, result={}", toolName, result);
            return result;
        } catch (Exception e) {
            log.error("Tool call failed: name={}, arguments={}", toolName, toolInput, e);
            throw e;
        }
    }
}
