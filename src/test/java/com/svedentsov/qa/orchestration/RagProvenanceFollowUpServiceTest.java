package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.assistant.contract.AssistantConversationPort;
import com.svedentsov.qa.assistant.contract.AssistantEvidenceCitation;
import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.orchestration.conversation.AcceptedUserTurn;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.adapter.JdkFlowAdapter;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RagProvenanceFollowUpServiceTest {

    @Mock private ChatMessageRepository messages;
    @Mock private AssistantConversationPort conversation;

    @Test
    void countsUniqueDurableSourcesFromPreviousAssistantOnActiveBranch() {
        UUID sessionId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID turnId = UUID.randomUUID();
        UUID assistantId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        ChatMessage previous = ChatMessage.builder()
                .id(assistantId)
                .sessionId(sessionId)
                .branchId(branchId)
                .role(MessageRole.ASSISTANT)
                .content("answer")
                .build();
        AssistantEvidenceCitation first = new AssistantEvidenceCitation(
                UUID.randomUUID(), assistantId, 0, UUID.randomUUID(), sourceId, versionId,
                "chunk-1", "a".repeat(64), "First excerpt", "source-a.txt", 0.9
        );
        AssistantEvidenceCitation duplicateChunk = new AssistantEvidenceCitation(
                UUID.randomUUID(), assistantId, 1, UUID.randomUUID(), sourceId, versionId,
                "chunk-2", "a".repeat(64), "Second excerpt", "source-a.txt", 0.8
        );
        AcceptedUserTurn accepted = new AcceptedUserTurn(
                sessionId,
                turnId,
                branchId,
                turnId,
                "Сколько уникальных источников было использовано в предыдущем ответе?",
                AssistantInteractionMode.AGENT
        );
        when(messages.findLatestBySessionId(sessionId, 24)).thenReturn(Flux.just(previous));
        when(conversation.citationsForMessages(List.of(assistantId))).thenReturn(
                JdkFlowAdapter.publisherToFlowPublisher(Flux.just(first, duplicateChunk))
        );

        RagProvenanceFollowUpService service = new RagProvenanceFollowUpService(messages, conversation);

        StepVerifier.create(service.answer(accepted))
                .assertNext(answer -> {
                    assertThat(answer.answer())
                            .contains("1 уникальный источник")
                            .contains("source-a.txt");
                    assertThat(answer.sourceCitations()).singleElement()
                            .satisfies(citation -> assertThat(citation.metadata())
                                    .containsEntry("sourceId", sourceId.toString())
                                    .containsEntry("versionId", versionId.toString())
                                    .containsEntry("contentHash", "a".repeat(64))
                                    .containsEntry("retrievalPath", "PROVENANCE_FOLLOW_UP"));
                })
                .verifyComplete();
    }

    @Test
    void ordinaryQuestionDoesNotReadConversationLineage() {
        UUID sessionId = UUID.randomUUID();
        UUID turnId = UUID.randomUUID();
        AcceptedUserTurn accepted = new AcceptedUserTurn(
                sessionId,
                turnId,
                UUID.randomUUID(),
                turnId,
                "Сколько источников упоминают SLA?",
                AssistantInteractionMode.AGENT
        );
        RagProvenanceFollowUpService service = new RagProvenanceFollowUpService(messages, conversation);

        StepVerifier.create(service.answer(accepted)).verifyComplete();

        verify(messages, never()).findLatestBySessionId(sessionId, 24);
    }

    @Test
    void limitsPreviousFileInventoryDeterministically() {
        UUID sessionId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID turnId = UUID.randomUUID();
        UUID assistantId = UUID.randomUUID();
        List<SourceCitation> inventory = IntStream.rangeClosed(1, 12)
                .mapToObj(index -> new SourceCitation(
                        "scale-" + index + ".txt",
                        "Доступный файл: scale-" + index + ".txt",
                        Map.of(
                                "doc_type", "file_inventory",
                                "source_file_id", UUID.randomUUID().toString()
                        ),
                        "file-inventory-" + index,
                        1.0f
                ))
                .toList();
        ChatMessage previous = ChatMessage.builder()
                .id(assistantId)
                .sessionId(sessionId)
                .branchId(branchId)
                .role(MessageRole.ASSISTANT)
                .content("Доступные файлы")
                .sourceCitations(inventory)
                .build();
        AcceptedUserTurn accepted = new AcceptedUserTurn(
                sessionId,
                turnId,
                branchId,
                turnId,
                "оставь только 10",
                AssistantInteractionMode.AGENT
        );
        when(messages.findLatestBySessionId(sessionId, 24)).thenReturn(Flux.just(previous));
        when(conversation.citationsForMessages(List.of(assistantId))).thenReturn(
                JdkFlowAdapter.publisherToFlowPublisher(Flux.empty())
        );

        RagProvenanceFollowUpService service = new RagProvenanceFollowUpService(messages, conversation);

        StepVerifier.create(service.answer(accepted))
                .assertNext(answer -> {
                    assertThat(answer.answer()).startsWith("Доступные файлы:");
                    assertThat(answer.answer().lines().filter(line -> line.startsWith("- "))).hasSize(10);
                    assertThat(answer.answer()).contains("scale\\-10\\.txt").doesNotContain("scale\\-11\\.txt");
                    assertThat(answer.sourceCitations()).hasSize(10);
                    assertThat(answer.sourceCitations()).allSatisfy(citation ->
                            assertThat(citation.metadata())
                                    .containsEntry("retrievalPath", "PROVENANCE_FOLLOW_UP"));
                    assertThat(answer.modelName()).isEqualTo("file-inventory-follow-up");
                })
                .verifyComplete();
    }
}
