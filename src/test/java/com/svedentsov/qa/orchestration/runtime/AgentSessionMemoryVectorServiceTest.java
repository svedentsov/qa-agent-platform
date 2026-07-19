package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.optimization.VectorStoreRepository;
import com.svedentsov.qa.rag.retrieval.search.VectorSearchService;
import com.svedentsov.qa.shared.caching.VectorCacheService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentSessionMemoryVectorServiceTest {

    @Mock
    private VectorSearchService vectorSearchService;

    @Mock
    private VectorStore vectorStore;

    @Mock
    private VectorStoreRepository vectorStoreRepository;

    @Mock
    private VectorCacheService vectorCacheService;

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void indexMessagesWritesIsolatedSessionMemoryMetadata() {
        AgentSessionMemoryVectorService service = service();
        UUID sessionId = UUID.randomUUID();
        UUID messageId = UUID.randomUUID();
        ChatMessage message = ChatMessage.builder()
                .id(messageId)
                .sessionId(sessionId)
                .role(MessageRole.USER)
                .content("Remember this payment retry detail")
                .createdAt(OffsetDateTime.now())
                .interactionMode(AssistantInteractionMode.AGENT)
                .build();
        when(vectorStoreRepository.deleteByDocumentIds(anyList())).thenReturn(Mono.just(0L));

        StepVerifier.create(service.indexMessages(List.of(message)))
                .verifyComplete();

        ArgumentCaptor<List> documentCaptor = ArgumentCaptor.forClass(List.class);
        verify(vectorStore).add(documentCaptor.capture());
        List<Document> documents = documentCaptor.getValue();
        assertThat(documents).hasSize(1);
        Document document = documents.getFirst();
        assertThat(document.getId()).isEqualTo(messageId.toString());
        assertThat(document.getText()).isEqualTo("Remember this payment retry detail");
        assertThat(document.getMetadata())
                .containsEntry("doc_type", AgentSessionMemoryVectorService.DOC_TYPE)
                .containsEntry("source", "chat_message")
                .containsEntry("documentId", "chat-message:" + messageId)
                .containsEntry("index_status", "INDEXED")
                .containsEntry("sessionId", sessionId.toString())
                .containsEntry("messageId", messageId.toString())
                .containsEntry("role", "USER")
                .containsEntry("interactionMode", "AGENT");
        verify(vectorCacheService).evictAll();
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void indexMessagesTruncatesLongContentBeforeEmbedding() {
        AgentSessionMemoryVectorService service = service();
        UUID sessionId = UUID.randomUUID();
        UUID messageId = UUID.randomUUID();
        String longContent = "parallel delegation result ".repeat(200);
        ChatMessage message = ChatMessage.builder()
                .id(messageId)
                .sessionId(sessionId)
                .role(MessageRole.ASSISTANT)
                .content(longContent)
                .createdAt(OffsetDateTime.now())
                .interactionMode(AssistantInteractionMode.AGENT)
                .build();
        when(vectorStoreRepository.deleteByDocumentIds(anyList())).thenReturn(Mono.just(0L));

        StepVerifier.create(service.indexMessages(List.of(message)))
                .verifyComplete();

        ArgumentCaptor<List> documentCaptor = ArgumentCaptor.forClass(List.class);
        verify(vectorStore).add(documentCaptor.capture());
        Document document = (Document) documentCaptor.getValue().getFirst();
        assertThat(document.getText())
                .hasSizeLessThanOrEqualTo(512)
                .startsWith("parallel delegation result");
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void indexMessagesAddsDocumentsIndividuallyToKeepEmbeddingInputsSmall() {
        AgentSessionMemoryVectorService service = service();
        UUID sessionId = UUID.randomUUID();
        ChatMessage userMessage = ChatMessage.builder()
                .id(UUID.randomUUID())
                .sessionId(sessionId)
                .role(MessageRole.USER)
                .content("parallel delegation request")
                .createdAt(OffsetDateTime.now())
                .interactionMode(AssistantInteractionMode.AGENT)
                .build();
        ChatMessage assistantMessage = ChatMessage.builder()
                .id(UUID.randomUUID())
                .sessionId(sessionId)
                .role(MessageRole.ASSISTANT)
                .content("parallel delegation result ".repeat(80))
                .createdAt(OffsetDateTime.now())
                .interactionMode(AssistantInteractionMode.AGENT)
                .build();
        when(vectorStoreRepository.deleteByDocumentIds(anyList())).thenReturn(Mono.just(0L));

        StepVerifier.create(service.indexMessages(List.of(userMessage, assistantMessage)))
                .verifyComplete();

        ArgumentCaptor<List> documentCaptor = ArgumentCaptor.forClass(List.class);
        verify(vectorStore, times(2)).add(documentCaptor.capture());
        assertThat(documentCaptor.getAllValues())
                .allSatisfy(batch -> assertThat(batch).hasSize(1));
    }

    @Test
    void searchMapsVectorDocumentsAndRestrictsBySessionRoleAndDocType() {
        AgentSessionMemoryVectorService service = service();
        UUID sessionId = UUID.randomUUID();
        UUID messageId = UUID.randomUUID();
        Document document = new Document(
                "vector-row-1",
                "Remembered vector context",
                Map.of(
                        "documentId", "chat-message:" + messageId,
                        "messageId", messageId.toString(),
                        "role", "ASSISTANT",
                        "score", 0.91d
                )
        );
        when(vectorSearchService.search(eq(List.of("payment retry")), eq(3), anyDouble(), any(Filter.Expression.class), eq(null)))
                .thenReturn(Mono.just(List.of(document)));

        StepVerifier.create(service.search(sessionId, "payment retry", "assistant", 3))
                .assertNext(matches -> {
                    assertThat(matches).hasSize(1);
                    assertThat(matches.getFirst())
                            .isEqualTo(new AgentSessionMemoryVectorMatch(
                                    messageId.toString(),
                                    "chat-message:" + messageId,
                                    "ASSISTANT",
                                    "Remembered vector context",
                                    0.91d
                            ));
                })
                .verifyComplete();

        ArgumentCaptor<Filter.Expression> filterCaptor = ArgumentCaptor.forClass(Filter.Expression.class);
        verify(vectorSearchService).search(eq(List.of("payment retry")), eq(3), anyDouble(), filterCaptor.capture(), eq(null));
        Filter.Expression filter = filterCaptor.getValue();
        assertThat(containsEq(filter, "doc_type", AgentSessionMemoryVectorService.DOC_TYPE)).isTrue();
        assertThat(containsEq(filter, "sessionId", sessionId.toString())).isTrue();
        assertThat(containsEq(filter, "index_status", "INDEXED")).isTrue();
        assertThat(containsEq(filter, "role", "ASSISTANT")).isTrue();
    }

    private AgentSessionMemoryVectorService service() {
        return new AgentSessionMemoryVectorService(
                vectorSearchService,
                vectorStore,
                vectorStoreRepository,
                vectorCacheService,
                new OrchestrationBackgroundProcessSupervisor()
        );
    }

    private boolean containsEq(Filter.Expression expression, String key, String value) {
        if (expression == null) {
            return false;
        }
        if (expression.type() == Filter.ExpressionType.EQ
                && expression.left() instanceof Filter.Key filterKey
                && expression.right() instanceof Filter.Value filterValue) {
            return key.equals(filterKey.key()) && value.equals(String.valueOf(filterValue.value()));
        }
        boolean leftMatches = expression.left() instanceof Filter.Expression left && containsEq(left, key, value);
        boolean rightMatches = expression.right() instanceof Filter.Expression right && containsEq(right, key, value);
        return leftMatches || rightMatches;
    }
}
