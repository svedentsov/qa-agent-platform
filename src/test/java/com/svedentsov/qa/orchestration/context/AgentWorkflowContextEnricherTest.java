package com.svedentsov.qa.orchestration.context;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.orchestration.security.WorkflowSecurityContextKeys;
import com.svedentsov.qa.knowledge.service.KnowledgeBaseService;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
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
        enricher = new AgentWorkflowContextEnricher(knowledgeBaseService, fileContentService, ftsRepository);
    }

    @Test
    void returnsBaseContextWhenRequestHasNoExplicitKnowledgeOrFiles() {
        UniversalRequest request = request(null, null);

        StepVerifier.create(enricher.enrich(request))
                .assertNext(context -> {
                    assertThat(context.payload()).containsEntry("query", "Build regression tests");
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
                    assertThat(requestIdentity.get("permissions")).isEqualTo(List.of("AGENT_WORKFLOW_RUN"));
                    assertThat(requestIdentity.get("projectIds")).isEqualTo(List.of("project-a"));
                    assertThat(requestIdentity.get("tenantIds")).isEqualTo(List.of("tenant-1"));
                    assertThat(context.payload())
                            .containsEntry("projectId", "project-a")
                            .containsEntry("tenantId", "tenant-1")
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

        when(ftsRepository.findIndexedByExplicitSources(List.of(pageId), List.of(fileId), 6))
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
    void omitsKnowledgeContextWhenExplicitDocumentsAreUnavailable() {
        UUID pageId = UUID.randomUUID();
        UniversalRequest request = request(null, List.of(pageId));

        when(ftsRepository.findIndexedByExplicitSources(List.of(pageId), null, 6))
                .thenReturn(Mono.just(List.of()));
        when(knowledgeBaseService.getDocuments(List.of(pageId))).thenReturn(Flux.empty());

        StepVerifier.create(enricher.enrich(request))
                .assertNext(context -> assertThat(context.payload())
                        .doesNotContainKey(AgentWorkflowContextEnricher.KNOWLEDGE_CONTEXT_KEY))
                .verifyComplete();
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

        when(ftsRepository.findIndexedByExplicitSources(null, List.of(fileId), 6))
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

        when(ftsRepository.findIndexedByExplicitSources(null, List.of(fileId), 6))
                .thenReturn(Mono.just(List.of(indexedFileDocument)));

        StepVerifier.create(enricher.enrich(request))
                .assertNext(context -> {
                    Map<?, ?> knowledgeContext = (Map<?, ?>) context.payload()
                            .get(AgentWorkflowContextEnricher.KNOWLEDGE_CONTEXT_KEY);
                    assertThat(knowledgeContext.get("sourceCount")).isEqualTo(1);
                    assertThat((String) knowledgeContext.get("summary")).contains("Indexed file marker");
                })
                .verifyComplete();

        verifyNoInteractions(fileContentService);
    }

    @Test
    void truncatesLongSnippetsBeforeAddingThemToPlannerContext() {
        UUID pageId = UUID.randomUUID();
        String longText = "A".repeat(2_400);
        Document document = new Document(longText, Map.of("source", "Long page"));
        UniversalRequest request = request(null, List.of(pageId));

        when(ftsRepository.findIndexedByExplicitSources(List.of(pageId), null, 6))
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
