package com.payflow.mcp.audit;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** The complete history of every tool call an AI agent has ever made against this system. */
@RestController
public class McpAuditController {

    private final McpAuditRepository repository;

    public McpAuditController(McpAuditRepository repository) {
        this.repository = repository;
    }

    @GetMapping("/mcp/invocations")
    public List<McpInvocationRecord> recentInvocations(@RequestParam(defaultValue = "50") int limit) {
        return repository.findRecent(limit);
    }
}
