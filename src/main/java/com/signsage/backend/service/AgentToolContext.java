package com.signsage.backend.service;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Component
public class AgentToolContext {

    private final ThreadLocal<List<String>> toolsUsed = ThreadLocal.withInitial(ArrayList::new);

    public void start() {
        toolsUsed.remove();
        toolsUsed.set(new ArrayList<>());
    }

    public void addTool(String toolName) {
        toolsUsed.get().add(toolName);
    }

    public List<String> getToolsUsed() {
        return new ArrayList<>(toolsUsed.get());
    }

    public void clear() {
        toolsUsed.remove();
    }
}
