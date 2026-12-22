package com.payflow.rag.feedback;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

/**
 * Plain JdbcTemplate, not JPA — this service has no other JPA entities (pgvector and chat-memory
 * manage their own schemas directly), so adding a whole ORM layer for two small tables would be
 * more machinery than the feature needs.
 */
@Repository
public class AssistantFeedbackRepository {

    private final JdbcTemplate jdbcTemplate;

    public AssistantFeedbackRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void save(UUID questionId, String question, boolean helpful) {
        // The postgresql JDBC driver can't infer a SQL type for a bound java.time.Instant
        // directly (PSQLException: "Can't infer the SQL type...") — java.sql.Timestamp is what
        // it actually knows how to bind.
        jdbcTemplate.update(
                "INSERT INTO assistant_feedback (id, question_id, question, helpful, created_at) VALUES (?, ?, ?, ?, ?)",
                UUID.randomUUID(), questionId, question, helpful, Timestamp.from(Instant.now()));
    }
}
