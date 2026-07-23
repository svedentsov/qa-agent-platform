package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.web.domain.model.FileMetadata;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;

class AgentFollowUpContextResolverTest {

    private final ChatMessageRepository repository = mock(ChatMessageRepository.class);
    private final AgentFollowUpContextResolver resolver = new AgentFollowUpContextResolver(repository);

    @Test
    void registryEnabledLeavesAttachmentFreeFollowUpForDurableAcceptedTurnInheritance() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setSourceRegistryEnabled(true);
        resolver.setWorkflowProperties(properties);
        UniversalRequest request = request("show the exact document content", UUID.randomUUID());

        StepVerifier.create(resolver.resolve(request))
                .assertNext(resolved -> assertThat(resolved).isSameAs(request))
                .verifyComplete();

        verifyNoInteractions(repository);
    }

    @Test
    void inheritsRecentNamedFileForExactTextFollowUp() {
        UUID sessionId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        UniversalRequest request = request(
                "Выведи точный текст файла source_text_1.txt полностью без пересказа.",
                sessionId
        );
        when(repository.findLatestBySessionId(sessionId, 20))
                .thenReturn(Flux.just(
                        message(MessageRole.ASSISTANT, null),
                        message(MessageRole.USER, List.of(Map.of(
                                "id", fileId.toString(),
                                "name", "source_text_1.txt",
                                "type", "FILE"
                        )))
                ));

        StepVerifier.create(resolver.resolve(request))
                .assertNext(resolved -> {
                    assertThat(resolved).isNotSameAs(request);
                    assertThat(resolved.fileIds()).containsExactly(fileId);
                    assertThat(resolved.knowledgePageIds()).isNull();
                    assertThat(resolved.query()).isEqualTo(request.query());
                })
                .verifyComplete();
    }

    @Test
    void inheritsOnlyRecentAttachmentForTokenRepeatFollowUp() {
        UUID sessionId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        UniversalRequest request = request(
                "Повтори токен из ранее загруженного файла, не выбирая его заново.",
                sessionId
        );
        when(repository.findLatestBySessionId(sessionId, 20))
                .thenReturn(Flux.just(
                        message(MessageRole.ASSISTANT, null),
                        message(MessageRole.USER, List.of(Map.of(
                                "id", fileId.toString(),
                                "name", "agent-mode-file-a-20260718.txt",
                                "type", "FILE"
                        )))
                ));

        StepVerifier.create(resolver.resolve(request))
                .assertNext(resolved -> assertThat(resolved.fileIds()).containsExactly(fileId))
                .verifyComplete();
    }

    @Test
    void inheritsKnowledgeAttachmentForImmediateTopicalQuestion() {
        UUID sessionId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UniversalRequest request = request("Какой основной продукт компании?", sessionId);
        when(repository.findLatestBySessionId(sessionId, 20))
                .thenReturn(Flux.just(
                        message(MessageRole.ASSISTANT, null),
                        message(MessageRole.USER, List.of(Map.of(
                                "id", pageId.toString(),
                                "name", "source_text_1.txt",
                                "type", "KNOWLEDGE"
                        )))
                ));

        StepVerifier.create(resolver.resolve(request))
                .assertNext(resolved -> {
                    assertThat(resolved.fileIds()).isNull();
                    assertThat(resolved.knowledgePageIds()).containsExactly(pageId);
                })
                .verifyComplete();
    }

    @Test
    void implicitQuestionDoesNotReachPastLatestAttachmentFreeUserTurn() {
        UUID sessionId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UniversalRequest request = request("Какой основной продукт компании?", sessionId);
        when(repository.findLatestBySessionId(sessionId, 20))
                .thenReturn(Flux.just(
                        message(MessageRole.ASSISTANT, null),
                        message(MessageRole.USER, null),
                        message(MessageRole.ASSISTANT, null),
                        message(MessageRole.USER, List.of(Map.of(
                                "id", pageId.toString(),
                                "name", "source_text_1.txt",
                                "type", "KNOWLEDGE"
                        )))
                ));

        StepVerifier.create(resolver.resolve(request))
                .assertNext(resolved -> {
                    assertThat(resolved).isSameAs(request);
                    assertThat(resolved.knowledgePageIds()).isNull();
                })
                .verifyComplete();
    }

    @Test
    void explicitFileReferenceWithInformationWordingCanReuseOlderUniqueAttachment() {
        UUID sessionId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UniversalRequest request = request("Эта информация должна быть в файле.", sessionId);
        when(repository.findLatestBySessionId(sessionId, 20))
                .thenReturn(Flux.just(
                        message(MessageRole.ASSISTANT, null),
                        message(MessageRole.USER, null),
                        message(MessageRole.ASSISTANT, null),
                        message(MessageRole.USER, List.of(Map.of(
                                "id", pageId.toString(),
                                "name", "source_text_1.txt",
                                "type", "KNOWLEDGE"
                        )))
                ));

        StepVerifier.create(resolver.resolve(request))
                .assertNext(resolved -> {
                    assertThat(resolved.fileIds()).isNull();
                    assertThat(resolved.knowledgePageIds()).containsExactly(pageId);
                })
                .verifyComplete();
    }

    @Test
    void doesNotInheritOnlyRecentFileWhenDifferentFilenameIsMentioned() {
        UUID sessionId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        UniversalRequest request = request(
                "Выведи содержимое qa-agent-file-context-AGENT_FILE_CONTEXT_OK_1782908067788.txt",
                sessionId
        );
        when(repository.findLatestBySessionId(sessionId, 20))
                .thenReturn(Flux.just(message(MessageRole.USER, List.of(Map.of(
                        "id", fileId.toString(),
                        "name", "source_text_1.txt",
                        "type", "FILE"
                )))));

        StepVerifier.create(resolver.resolve(request))
                .assertNext(resolved -> {
                    assertThat(resolved).isSameAs(request);
                    assertThat(resolved.fileIds()).isNull();
                    assertThat(resolved.knowledgePageIds()).isNull();
                })
                .verifyComplete();
    }

    @Test
    void resolvesExplicitUploadedFilenameBeforeHistoryFallback() {
        UUID sessionId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        String fileName = "qa-agent-file-context-AGENT_FILE_CONTEXT_OK_1782908067788.txt";
        FileMetadataRepository fileRepository = mock(FileMetadataRepository.class);
        SecurityContextAccessor securityContextAccessor = mock(SecurityContextAccessor.class);
        AgentFollowUpContextResolver resolver = new AgentFollowUpContextResolver(
                repository,
                fileRepository,
                securityContextAccessor
        );
        UniversalRequest request = request("show file " + fileName, sessionId);
        FileMetadata metadata = FileMetadata.builder()
                .id(fileId)
                .userName("demo-admin")
                .fileName(fileName)
                .build();
        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just("demo-admin"));
        when(fileRepository.findFirstByUserNameAndFileNameOrderByCreatedAtDesc("demo-admin", fileName))
                .thenReturn(Mono.just(metadata));

        StepVerifier.create(resolver.resolve(request))
                .assertNext(resolved -> {
                    assertThat(resolved).isNotSameAs(request);
                    assertThat(resolved.fileIds()).containsExactly(fileId);
                    assertThat(resolved.knowledgePageIds()).isNull();
                })
                .verifyComplete();
    }

    @Test
    void resolvesRussianExplicitUploadedFilenameWithTrailingMarker() {
        UUID sessionId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        String fileName = "qa-agent-file-context-AGENT_FILE_CONTEXT_OK_1782908067788.txt";
        FileMetadataRepository fileRepository = mock(FileMetadataRepository.class);
        SecurityContextAccessor securityContextAccessor = mock(SecurityContextAccessor.class);
        AgentFollowUpContextResolver resolver = new AgentFollowUpContextResolver(
                repository,
                fileRepository,
                securityContextAccessor
        );
        UniversalRequest request = request(
                "Выведи содержимое " + fileName + " RETEST_UI_ROUTE_FIX_20260702",
                sessionId
        );
        FileMetadata metadata = FileMetadata.builder()
                .id(fileId)
                .userName("demo-admin")
                .fileName(fileName)
                .build();
        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just("demo-admin"));
        when(fileRepository.findFirstByUserNameAndFileNameOrderByCreatedAtDesc("demo-admin", fileName))
                .thenReturn(Mono.just(metadata));

        StepVerifier.create(resolver.resolve(request))
                .assertNext(resolved -> {
                    assertThat(resolved).isNotSameAs(request);
                    assertThat(resolved.fileIds()).containsExactly(fileId);
                    assertThat(resolved.knowledgePageIds()).isNull();
                })
                .verifyComplete();
    }

    @Test
    void resolvesKnowledgeFileUrlAsExplicitFileContext() {
        UUID sessionId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        UniversalRequest request = request(
                "show file http://localhost:8080/knowledge/files/" + fileId,
                sessionId
        );

        StepVerifier.create(resolver.resolve(request))
                .assertNext(resolved -> {
                    assertThat(resolved).isNotSameAs(request);
                    assertThat(resolved.fileIds()).containsExactly(fileId);
                    assertThat(resolved.knowledgePageIds()).isNull();
                })
                .verifyComplete();
    }

    @Test
    void resolvesKnowledgePageUrlAsExplicitPageContext() {
        UUID sessionId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UniversalRequest request = request(
                "show document http://localhost:8080/knowledge/" + pageId + "?tab=content",
                sessionId
        );

        StepVerifier.create(resolver.resolve(request))
                .assertNext(resolved -> {
                    assertThat(resolved).isNotSameAs(request);
                    assertThat(resolved.fileIds()).isNull();
                    assertThat(resolved.knowledgePageIds()).containsExactly(pageId);
                })
                .verifyComplete();
    }

    @Test
    void resolvesKnowledgePageUrlBeforeLexicalFollowUpGate() {
        UUID sessionId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UniversalRequest request = request(
                "напиши содержимое http://localhost:8080/knowledge/" + pageId,
                sessionId
        );

        StepVerifier.create(resolver.resolve(request))
                .assertNext(resolved -> {
                    assertThat(resolved).isNotSameAs(request);
                    assertThat(resolved.fileIds()).isNull();
                    assertThat(resolved.knowledgePageIds()).containsExactly(pageId);
                })
                .verifyComplete();
    }

    @Test
    void marksMalformedLoopbackKnowledgeRouteForDurableFailClosedResolution() {
        UUID sessionId = UUID.randomUUID();
        UniversalRequest request = request(
                "read http://localhost:8080/knowledge/not-a-uuid and http://localhost:8080/knowledge/123",
                sessionId
        );

        StepVerifier.create(resolver.resolve(request))
                .assertNext(resolved -> {
                    assertThat(resolved).isNotSameAs(request);
                    assertThat(resolved.knowledgePageIds())
                            .containsExactly(AgentSourceUrlParser.MALFORMED_SOURCE_ID);
                })
                .verifyComplete();
    }

    @Test
    void neverPromotesExternalKnowledgeLikeUrlToLocalSourceId() {
        UUID sessionId = UUID.randomUUID();
        UUID localPageId = UUID.randomUUID();
        UniversalRequest request = request(
                "read https://example.invalid/knowledge/" + localPageId,
                sessionId
        );

        StepVerifier.create(resolver.resolve(request))
                .assertNext(resolved -> {
                    assertThat(resolved).isNotSameAs(request);
                    assertThat(resolved.knowledgePageIds())
                            .containsExactly(AgentSourceUrlParser.MALFORMED_SOURCE_ID);
                })
                .verifyComplete();

        verifyNoInteractions(repository);
    }

    @Test
    void ignoresKnowledgeUrlInsideMarkdownCodeLiteral() {
        UUID sessionId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        UniversalRequest request = request(
                "Explain this example:\n```text\nhttp://localhost:8080/knowledge/" + pageId + "\n```",
                sessionId
        );

        StepVerifier.create(resolver.resolve(request))
                .assertNext(resolved -> assertThat(resolved).isSameAs(request))
                .verifyComplete();

        verifyNoInteractions(repository);
    }

    @Test
    void decodesPercentEncodedUuidHyphensButRejectsEncodedSlash() {
        UUID sessionId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        String encodedHyphenId = pageId.toString().replace("-", "%2D");
        UniversalRequest supported = request(
                "read http://localhost:8080/knowledge/" + encodedHyphenId,
                sessionId
        );
        UniversalRequest rejected = request(
                "read http://localhost:8080/knowledge/" + pageId + "%2Fchild",
                sessionId
        );

        StepVerifier.create(resolver.resolve(supported))
                .assertNext(resolved -> assertThat(resolved.knowledgePageIds()).containsExactly(pageId))
                .verifyComplete();
        StepVerifier.create(resolver.resolve(rejected))
                .assertNext(resolved -> assertThat(resolved.knowledgePageIds())
                        .containsExactly(AgentSourceUrlParser.MALFORMED_SOURCE_ID))
                .verifyComplete();
    }

    @Test
    void doesNotInheritFileForUnrelatedFollowUp() {
        UUID sessionId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        UniversalRequest request = request("Составь список рисков для релиза.", sessionId);

        StepVerifier.create(resolver.resolve(request))
                .assertNext(resolved -> {
                    assertThat(resolved).isSameAs(request);
                    assertThat(resolved.fileIds()).isNull();
                })
                .verifyComplete();
    }

    @Test
    void keepsExplicitFileSelectionUnchanged() {
        UUID sessionId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        UniversalRequest request = new UniversalRequest(
                "Выведи точный текст файла.",
                sessionId,
                null,
                null,
                null,
                null,
                null,
                List.of(fileId),
                null,
                null,
                null,
                null,
                InteractionMode.AGENT
        );

        StepVerifier.create(resolver.resolve(request))
                .assertNext(resolved -> assertThat(resolved).isSameAs(request))
                .verifyComplete();
    }

    private UniversalRequest request(String query, UUID sessionId) {
        return new UniversalRequest(
                query,
                sessionId,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                InteractionMode.AGENT
        );
    }

    private ChatMessage message(MessageRole role, List<Map<String, String>> attachments) {
        return ChatMessage.builder()
                .id(UUID.randomUUID())
                .sessionId(UUID.randomUUID())
                .role(role)
                .content("message")
                .attachments(attachments)
                .build();
    }
}
