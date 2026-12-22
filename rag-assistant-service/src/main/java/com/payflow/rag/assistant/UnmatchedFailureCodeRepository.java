package com.payflow.rag.assistant;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * A row here means a REAL transaction's live failure code had no matching runbook — neither
 * semantically nor via the exact-match filter safety net (see AssistantService.ground). Turns
 * "the assistant occasionally doesn't know something" from a log line someone has to go looking
 * for into a queryable table someone can actually build a runbook-coverage report against.
 */
@Repository
public class UnmatchedFailureCodeRepository {

    private final JdbcTemplate jdbcTemplate;

    public UnmatchedFailureCodeRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void recordSighting(String failureCode) {
        jdbcTemplate.update("""
                INSERT INTO unmatched_failure_codes (failure_code, occurrences, first_seen_at, last_seen_at)
                VALUES (?, 1, now(), now())
                ON CONFLICT (failure_code) DO UPDATE SET
                    occurrences = unmatched_failure_codes.occurrences + 1,
                    last_seen_at = now()
                """, failureCode);
    }
}
