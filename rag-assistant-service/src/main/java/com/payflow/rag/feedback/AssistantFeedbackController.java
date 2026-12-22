package com.payflow.rag.feedback;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
public class AssistantFeedbackController {

    private final AssistantFeedbackRepository repository;

    public AssistantFeedbackController(AssistantFeedbackRepository repository) {
        this.repository = repository;
    }

    /** questionId is the id echoed back in every AskResponse/stream "meta" event — ties feedback to the exact exchange it's about. */
    @PostMapping("/assistant/feedback")
    public void submitFeedback(@Valid @RequestBody FeedbackRequest request) {
        repository.save(request.questionId(), request.question(), request.helpful());
    }

    public record FeedbackRequest(@NotNull UUID questionId, String question, boolean helpful) {
    }
}
