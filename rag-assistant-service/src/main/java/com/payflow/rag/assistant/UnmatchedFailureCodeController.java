package com.payflow.rag.assistant;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Ops-facing: "which failure codes has the assistant seen live that it has no runbook for, and how often." */
@RestController
public class UnmatchedFailureCodeController {

    private final JdbcTemplate jdbcTemplate;

    public UnmatchedFailureCodeController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping("/assistant/unmatched-failure-codes")
    public List<UnmatchedFailureCodeView> list() {
        return jdbcTemplate.query(
                "SELECT failure_code, occurrences, first_seen_at, last_seen_at FROM unmatched_failure_codes ORDER BY occurrences DESC",
                (rs, rowNum) -> new UnmatchedFailureCodeView(
                        rs.getString("failure_code"), rs.getInt("occurrences"),
                        rs.getString("first_seen_at"), rs.getString("last_seen_at")));
    }

    public record UnmatchedFailureCodeView(String failureCode, int occurrences, String firstSeenAt, String lastSeenAt) {
    }
}
