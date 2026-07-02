package com.svedentsov.qa.orchestration.runtime;

/**
 * Один найденный фрагмент session memory из vector store.
 *
 * <p>Match содержит идентификаторы сообщения/документа, роль, короткое содержимое и score,
 * достаточные для объяснимой трассы поиска без раскрытия лишней истории.</p>
 */
public record AgentSessionMemoryVectorMatch(
        String messageId,
        String documentId,
        String role,
        String content,
        double score
) {
}
