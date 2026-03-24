package com.svedentsov.rag.rag.postprocessing;

import com.svedentsov.rag.rag.domain.model.RagAnswer;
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
