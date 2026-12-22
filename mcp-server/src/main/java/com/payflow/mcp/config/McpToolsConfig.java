package com.payflow.mcp.config;

import com.payflow.mcp.tools.PayflowMcpTools;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class McpToolsConfig {

    /** McpServerAutoConfiguration picks up any ToolCallbackProvider bean and registers its methods as MCP tools automatically. */
    @Bean
    public ToolCallbackProvider payflowToolCallbackProvider(PayflowMcpTools tools) {
        return MethodToolCallbackProvider.builder().toolObjects(tools).build();
    }
}
