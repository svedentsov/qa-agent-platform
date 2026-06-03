package com.svedentsov.qa.knowledge.agent.model;

import java.util.UUID;

public record LoadedKnowledgeDocument(
        String sourceType,
        UUID sourceId,
        UUID fileId,
        UUID pageId,
        UUID spaceId,
        String title,
        String content
) {
}
