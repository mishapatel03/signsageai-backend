package com.signsage.backend.config;

import com.signsage.backend.service.SignSageAgentTools;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class McpToolConfig {

    @Bean
    public MethodToolCallbackProvider signSageMcpToolCallbackProvider(SignSageAgentTools signSageAgentTools) {
        return MethodToolCallbackProvider.builder()
                .toolObjects(signSageAgentTools)
                .build();
    }
}
