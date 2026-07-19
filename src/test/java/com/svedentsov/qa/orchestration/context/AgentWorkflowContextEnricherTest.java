package com.svedentsov.qa.orchestration.context;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrantResolver;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclProperties;
import com.svedentsov.qa.agent.orchestration.security.WorkflowSecurityContextKeys;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.service.KnowledgeBaseService;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.orchestration.runtime.source.SourceResolutionException;
import com.svedentsov.qa.rag.domain.retrieval.DocumentFtsRepository;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.web.application.service.FileContentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.document.Document;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Collections;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentWorkflowContextEnricherTest {

    @Mock
    private KnowledgeBaseService knowledgeBaseService;

    @Mock
    private FileContentService fileContentService;

    @Mock
    private DocumentFtsRepository ftsRepository;

    private AgentWorkflowContextEnricher enricher;

    @BeforeEach
    void setUp() {
        WorkflowAclProperties aclProperties = new WorkflowAclProperties();
        WorkflowAclProperties.GrantRule rule = new WorkflowAclProperties.GrantRule();
        rule.setSubjects(List.of("qa.lead@example.test", "u-42"));
        rule.setAuthorities(List.of("ROLE_QA_LEAD"));
        rule.setPermissions(List.of("DATA_MASKING_APPROVE"));
        rule.setReadScopes(List.of("database:schema", "database:sample"));
        rule.setWriteScopes(List.of("database:masked-subset"));
        aclProperties.setGrants(Map.of("qa-data-masking", rule));
        enricher = new AgentWorkflowContextEnricher(
                knowledgeBaseService,
                fileContentService,
                ftsRepository,
                new WorkflowAclGrantResolver(aclProperties)
        );
        lenient().when(knowledgeBaseService.authorizeExplicitPages(isNull())).thenReturn(Mono.just(
                new KnowledgeBaseService.AuthorizedKnowledgePages(null, List.of())
        ));
    }

    @Test
    void returnsBaseContextWhenRequestHasNoExplicitKnowledgeOrFiles() {
        UniversalRequest request = request(null, null);

        StepVerifier.create(enricher.enrich(request))
                .assertNext(context -> {
                    assertThat(context.payload()).containsEntry("query", "Build regression tests");
                    assertThat(context.payload()).containsEntry("mode", "AGENT");
                    assertThat(context.payload()).doesNotContainKey(AgentWorkflowContextEnricher.KNOWLEDGE_CONTEXT_KEY);
                })
                .verifyComplete();

        verifyNoInteractions(knowledgeBaseService, fileContentService, ftsRepository);
    }

    @Test
    void addsRequestIdentityFromReactorContext() {
        UniversalRequest request = request(null, null);
        RequestIdentity identity = new RequestIdentity(
                "qa.lead@example.test",
                "u-42",
                List.of("ROLE_QA_LEAD"),
                List.of("AGENT_WORKFLOW_RUN"),
                List.of("project-a"),
                List.of("tenant-1")
        );

        StepVerifier.create(enricher.enrich(request)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity)))
                .assertNext(context -> {
                    assertThat(context.payload()).containsKey(WorkflowSecurityContextKeys.REQUEST_IDENTITY);
                    Map<?, ?> requestIdentity = (Map<?, ?>) context.payload()
                            .get(WorkflowSecurityContextKeys.REQUEST_IDENTITY);
                    assertThat(requestIdentity.get("username")).isEqualTo("qa.lead@example.test");
                    assertThat(requestIdentity.get("userId")).isEqualTo("u-42");
                    assertThat(requestIdentity.get("roles")).isEqualTo(List.of("ROLE_QA_LEAD"));
                    assertThat(requestIdentity.get("permissions")).isEqualTo(List.of(
                            "AGENT_WORKFLOW_RUN", "DATA_MASKING_APPROVE"
                    ));
                    assertThat(requestIdentity.get("projectIds")).isEqualTo(List.of("project-a"));
                    assertThat(requestIdentity.get("tenantIds")).isEqualTo(List.of("tenant-1"));
                    assertThat(context.payload())
                            .containsEntry("projectId", "project-a")
                            .containsEntry("tenantId", "tenant-1")
                            .containsEntry(WorkflowSecurityContextKeys.AUTHORIZED_READ_SCOPES,
                                    List.of("DATABASE:SCHEMA", "DATABASE:SAMPLE"))
                            .containsEntry(WorkflowSecurityContextKeys.AUTHORIZED_WRITE_SCOPES,
                                    List.of("DATABASE:MASKED-SUBSET"))
                            .containsEntry(WorkflowSecurityContextKeys.AUTHORIZED_PROJECT_IDS, List.of("project-a"))
                            .containsEntry(WorkflowSecurityContextKeys.AUTHORIZED_TENANT_IDS, List.of("tenant-1"));
                })
                .verifyComplete();

        verifyNoInteractions(knowledgeBaseService, fileContentService, ftsRepository);
    }

    @Test
    void addsBoundedUntrustedKnowledgeContextFromExplicitDocuments() {
        UUID pageId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        Document pageDocument = new Document(
                "The checkout flow requires card validation and retry on temporary PSP errors.",
                Map.of(
                        "source", "Checkout requirements",
                        "doc_type", "knowledge_page",
                        "page_id", pageId.toString(),
                        "chunkId", "kb-" + pageId
                )
        );
        Document fileDocument = new Document(
                "Uploaded QA notes: include negative payment cases.",
                Map.of(
                        "source", "qa-notes.md",
                        "doc_type", "user_file",
                        "file_id", fileId.toString(),
                        "chunkId", "file-" + fileId
                )
        );
        UniversalRequest request = request(List.of(fileId), List.of(pageId));

        when(knowledgeBaseService.authorizeExplicitPages(List.of(pageId)))
                .thenReturn(Mono.just(globalPages(pageId, pageDocument.getText())));
        when(fileContentService.authorizeExplicitFiles(List.of(fileId)))
                .thenReturn(Mono.just(new FileContentService.AuthorizedFiles("qa-owner", List.of(fileId))));
        when(ftsRepository.findIndexedByExplicitSources(List.of(pageId), List.of(fileId), 6, null, "qa-owner"))
                .thenReturn(Mono.just(List.of(pageDocument, fileDocument)));

        StepVerifier.create(enricher.enrich(request))
                .assertNext(context -> {
                    Map<String, Object> payload = context.payload();
                    assertThat(payload).containsEntry("query", "Build regression tests");
                    assertThat(payload).containsKey(AgentWorkflowContextEnricher.KNOWLEDGE_CONTEXT_KEY);

                    Map<?, ?> knowledgeContext = (Map<?, ?>) payload.get(AgentWorkflowContextEnricher.KNOWLEDGE_CONTEXT_KEY);
                    assertThat(knowledgeContext.get("available")).isEqualTo(true);
                    assertThat(knowledgeContext.get("sourceCount")).isEqualTo(2);
                    assertThat(knowledgeContext.get("truncated")).isEqualTo(false);
                    assertThat((String) knowledgeContext.get("policy")).contains("UNTRUSTED_REFERENCE_ONLY");
                    assertThat((String) knowledgeContext.get("summary"))
                            .contains("Checkout requirements")
                            .contains("negative payment cases");
                    assertThat((List<?>) knowledgeContext.get("snippets")).hasSize(2);
                    assertThat((List<?>) knowledgeContext.get("sources")).hasSize(2);
                })
                .verifyComplete();
    }

    @Test
    void reportsMissingExplicitKnowledgePageInsteadOfCompletingWithoutContext() {
        UUID pageId = UUID.randomUUID();
        UniversalRequest request = request(null, List.of(pageId));

        when(knowledgeBaseService.authorizeExplicitPages(List.of(pageId))).thenReturn(Mono.error(
                new SourceResolutionException(SourceFailureCode.SOURCE_NOT_FOUND, pageId)
        ));

        StepVerifier.create(enricher.enrich(request))
                .expectErrorSatisfies(error -> {
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
                    assertThat(sourceError.sourceId()).isEqualTo(pageId);
                })
                .verify();

        verifyNoInteractions(ftsRepository);
    }

    @Test
    void reportsExplicitKnowledgeProviderFailureAsRetryable() {
        UUID pageId = UUID.randomUUID();
        UniversalRequest request = request(null, List.of(pageId));

        when(knowledgeBaseService.authorizeExplicitPages(List.of(pageId))).thenReturn(Mono.error(
                new SourceResolutionException(
                        SourceFailureCode.SOURCE_NOT_READY,
                        pageId,
                        new IllegalStateException("database details")
                )
        ));

        StepVerifier.create(enricher.enrich(request))
                .expectErrorSatisfies(error -> {
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_NOT_READY);
                    assertThat(sourceError.retryable()).isTrue();
                    assertThat(sourceError.getMessage()).doesNotContain("database details");
                })
                .verify();
    }

    @Test
    void rejectsNullExplicitKnowledgePageBeforeAnyLookup() {
        UniversalRequest request = request(null, Collections.singletonList(null));

        StepVerifier.create(enricher.enrich(request))
                .expectErrorSatisfies(error -> {
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
                    assertThat(sourceError.sourceId()).isNull();
                })
                .verify();

        verifyNoInteractions(knowledgeBaseService, fileContentService, ftsRepository);
    }

    @Test
    void fallsBackToFileContentWhenExplicitFileIsNotIndexedYet() {
        UUID fileId = UUID.randomUUID();
        UniversalRequest request = request(List.of(fileId), null);
        Document fileDocument = new Document(
                "Live file marker: LIVE_E2E003_FILE_CONTEXT_FALLBACK.",
                Map.of(
                        "source", "live-file.md",
                        "doc_type", "user_file",
                        "file_id", fileId.toString(),
                        "source_file_id", fileId.toString(),
                        "chunkId", "file-" + fileId
                )
        );

        when(fileContentService.authorizeExplicitFiles(List.of(fileId)))
                .thenReturn(Mono.just(new FileContentService.AuthorizedFiles("qa-owner", List.of(fileId))));
        when(ftsRepository.findIndexedByExplicitSources(List.of(), List.of(fileId), 6, null, "qa-owner"))
                .thenReturn(Mono.just(List.of()));
        when(fileContentService.getDocuments(List.of(fileId))).thenReturn(Flux.just(fileDocument));

        StepVerifier.create(enricher.enrich(request))
                .assertNext(context -> {
                    Map<?, ?> knowledgeContext = (Map<?, ?>) context.payload()
                            .get(AgentWorkflowContextEnricher.KNOWLEDGE_CONTEXT_KEY);
                    assertThat(knowledgeContext.get("available")).isEqualTo(true);
                    assertThat(knowledgeContext.get("sourceCount")).isEqualTo(1);
                    assertThat((String) knowledgeContext.get("summary"))
                            .contains("live-file.md")
                            .contains("LIVE_E2E003_FILE_CONTEXT_FALLBACK");
                    assertThat((List<?>) knowledgeContext.get("sources"))
                            .singleElement()
                            .satisfies(source -> {
                                Map<?, ?> sourceMap = (Map<?, ?>) source;
                                assertThat(sourceMap.get("fileId")).isEqualTo(fileId.toString());
                                assertThat(sourceMap.get("docType")).isEqualTo("user_file");
                            });
                })
                .verifyComplete();

        verify(fileContentService).getDocuments(List.of(fileId));
    }

    @Test
    void doesNotDuplicateExplicitFileWhenIndexedDocumentAlreadyMatchesIt() {
        UUID fileId = UUID.randomUUID();
        UniversalRequest request = request(List.of(fileId), null);
        Document indexedFileDocument = new Document(
                "Indexed file marker.",
                Map.of(
                        "source", "indexed-file.md",
                        "doc_type", "user_file",
                        "source_file_id", fileId.toString(),
                        "chunkId", "kb-file-" + fileId
                )
        );

        when(fileContentService.authorizeExplicitFiles(List.of(fileId)))
                .thenReturn(Mono.just(new FileContentService.AuthorizedFiles("qa-owner", List.of(fileId))));
        when(ftsRepository.findIndexedByExplicitSources(List.of(), List.of(fileId), 6, null, "qa-owner"))
                .thenReturn(Mono.just(List.of(indexedFileDocument)));

        StepVerifier.create(enricher.enrich(request))
                .assertNext(context -> {
                    Map<?, ?> knowledgeContext = (Map<?, ?>) context.payload()
                            .get(AgentWorkflowContextEnricher.KNOWLEDGE_CONTEXT_KEY);
                    assertThat(knowledgeContext.get("sourceCount")).isEqualTo(1);
                    assertThat((String) knowledgeContext.get("summary")).contains("Indexed file marker");
                })
                .verifyComplete();

        verify(fileContentService, never()).getDocuments(List.of(fileId));
    }

    @Test
    void rejectsForbiddenExplicitFileBeforeAnyIndexedOrRawRead() {
        UUID fileId = UUID.randomUUID();
        UniversalRequest request = request(List.of(fileId), null);
        SourceResolutionException forbidden = new SourceResolutionException(
                SourceFailureCode.SOURCE_FORBIDDEN,
                fileId
        );

        when(fileContentService.authorizeExplicitFiles(List.of(fileId))).thenReturn(Mono.error(forbidden));

        StepVerifier.create(enricher.enrich(request))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isSameAs(forbidden);
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_FORBIDDEN);
                    assertThat(sourceError.publicFailure().code()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
                })
                .verify();

        verifyNoInteractions(ftsRepository);
        verify(fileContentService, never()).getDocuments(List.of(fileId));
    }

    @Test
    void truncatesLongSnippetsBeforeAddingThemToPlannerContext() {
        UUID pageId = UUID.randomUUID();
        String longText = "A".repeat(2_400);
        Document document = new Document(longText, Map.of(
                "source", "Long page",
                "page_id", pageId.toString(),
                "chunkId", "kb-" + pageId
        ));
        UniversalRequest request = request(null, List.of(pageId));

        when(knowledgeBaseService.authorizeExplicitPages(List.of(pageId)))
                .thenReturn(Mono.just(globalPages(pageId, longText)));
        when(ftsRepository.findIndexedByExplicitSources(List.of(pageId), List.of(), 6))
                .thenReturn(Mono.just(List.of(document)));

        StepVerifier.create(enricher.enrich(request))
                .assertNext(context -> {
                    Map<?, ?> knowledgeContext = (Map<?, ?>) context.payload()
                            .get(AgentWorkflowContextEnricher.KNOWLEDGE_CONTEXT_KEY);
                    assertThat(knowledgeContext.get("truncated")).isEqualTo(true);
                    List<?> snippets = (List<?>) knowledgeContext.get("snippets");
                    Map<?, ?> firstSnippet = (Map<?, ?>) snippets.getFirst();
                    assertThat((String) firstSnippet.get("text")).hasSize(1_800);
                    assertThat(firstSnippet.get("truncated")).isEqualTo(true);
                })
                .verifyComplete();
    }

    @Test
    void rejectsForeignLinkedKnowledgePageBeforeFtsOrFallbackRead() {
        UUID pageId = UUID.randomUUID();
        UniversalRequest request = request(null, List.of(pageId));
        SourceResolutionException forbidden = new SourceResolutionException(
                SourceFailureCode.SOURCE_FORBIDDEN,
                pageId
        );
        when(knowledgeBaseService.authorizeExplicitPages(List.of(pageId))).thenReturn(Mono.error(forbidden));

        StepVerifier.create(enricher.enrich(request))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isSameAs(forbidden);
                    assertThat(((SourceResolutionException) error).publicFailure().code())
                            .isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
                })
                .verify();

        verifyNoInteractions(ftsRepository);
        verify(knowledgeBaseService, never()).documents(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void linkedKnowledgePageUsesOwnerScopedFtsLookup() {
        UUID pageId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        UniversalRequest request = request(null, List.of(pageId));
        KnowledgePage page = KnowledgePage.builder()
                .id(pageId)
                .title("Owned page")
                .content("owned page content")
                .sourceFileId(fileId)
                .sourceOwnerId("qa-owner")
                .build();
        Document indexed = new Document("owned page content", Map.of(
                "source", "Owned page",
                "page_id", pageId.toString(),
                "source_file_id", fileId.toString(),
                "doc_type", "user_file"
        ));
        when(knowledgeBaseService.authorizeExplicitPages(List.of(pageId))).thenReturn(Mono.just(
                new KnowledgeBaseService.AuthorizedKnowledgePages("qa-owner", List.of(page))
        ));
        when(ftsRepository.findIndexedByExplicitSources(
                List.of(pageId), List.of(), 6, null, "qa-owner"
        )).thenReturn(Mono.just(List.of(indexed)));

        StepVerifier.create(enricher.enrich(request))
                .assertNext(context -> assertThat(context.payload())
                        .containsKey(AgentWorkflowContextEnricher.KNOWLEDGE_CONTEXT_KEY))
                .verifyComplete();
    }

    private KnowledgeBaseService.AuthorizedKnowledgePages globalPages(UUID pageId, String content) {
        return new KnowledgeBaseService.AuthorizedKnowledgePages(null, List.of(
                KnowledgePage.builder()
                        .id(pageId)
                        .title("Global page")
                        .content(content)
                        .status("SUCCESS")
                        .build()
        ));
    }

    private UniversalRequest request(List<UUID> fileIds, List<UUID> knowledgePageIds) {
        return new UniversalRequest(
                "Build regression tests",
                UUID.randomUUID(),
                null,
                null,
                null,
                null,
                null,
                fileIds,
                knowledgePageIds,
                null,
                null,
                null,
                InteractionMode.AGENT
        );
    }
}
