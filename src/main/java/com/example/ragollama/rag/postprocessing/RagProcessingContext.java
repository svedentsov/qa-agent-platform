package com.example.ragollama.rag.postprocessing;

import com.example.ragollama.rag.domain.model.RagAnswer;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;

import java.util.List;
import java.util.UUID;

public record RagProcessingContext(
        String requestId,
        String originalQuery,
        List<Document> documents,
        Prompt prompt,
        RagAnswer response,
        UUID sessionId
) {
}
