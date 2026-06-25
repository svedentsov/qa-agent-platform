package com.svedentsov.qa.rag.fast;

import com.svedentsov.qa.knowledge.service.KnowledgeBaseService;
import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import com.svedentsov.qa.rag.domain.RagResponseProcessor;
import com.svedentsov.qa.rag.domain.retrieval.DocumentFtsRepository;
import com.svedentsov.qa.web.application.service.FileContentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.document.Document;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FastRagAnswerServiceTest {

    @Mock
    private KnowledgeBaseService knowledgeBaseService;

    @Mock
    private FileContentService fileContentService;

    @Mock
    private DocumentFtsRepository ftsRepository;

    @Mock
    private FastRagFactIndexService factIndexService;

    @Mock
    private RagResponseProcessor responseProcessor;

    private FastRagAnswerService service;

    @BeforeEach
    void setUp() {
        FastRagEligibilityPolicy eligibilityPolicy = new FastRagEligibilityPolicy(true, 240, 4);
        FastRagDocumentProvider documentProvider = new FastRagDocumentProvider(
                eligibilityPolicy,
                knowledgeBaseService,
                fileContentService,
                ftsRepository,
                true,
                4,
                "knowledge_page,confluence_page,external_research"
        );
        service = new FastRagAnswerService(
                eligibilityPolicy,
                documentProvider,
                factIndexService,
                responseProcessor
        );
    }

    @Test
    void extractsPlanSlaAndOwnerFromSelectedKnowledgePage() {
        UUID pageId = UUID.randomUUID();
        String query = "What SLA and owner does the Gold plan have?";
        RagQueryRequest request = new RagQueryRequest(query, UUID.randomUUID(), null, null, null, List.of(), List.of(pageId), null, null);
        Document document = new Document(
                "Facts table in prose: plan Bronze has SLA 12 hours and owner Support A; plan Gold has SLA 1 hour and owner Support C.",
                Map.of("source", "RAG UI Table Facts", "chunkId", "kb-" + pageId)
        );

        when(knowledgeBaseService.getDocuments(List.of(pageId))).thenReturn(Flux.just(document));
        when(fileContentService.getDocuments(List.of())).thenReturn(Flux.empty());
        when(responseProcessor.stabilizeFinalAnswerFromSources(anyString(), anyList(), eq(query)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        StepVerifier.create(service.answer(request))
                .assertNext(answer -> {
                    org.assertj.core.api.Assertions.assertThat(answer.answer())
                            .contains("Gold plan")
                            .contains("1 hour")
                            .contains("Support C")
                            .doesNotContain("Bronze");
                    org.assertj.core.api.Assertions.assertThat(answer.modelName()).isEqualTo(FastRagAnswerService.FAST_MODEL_NAME);
                    org.assertj.core.api.Assertions.assertThat(answer.finalPrompt()).isEqualTo(FastRagAnswerService.FAST_PROMPT_MARKER);
                    org.assertj.core.api.Assertions.assertThat(answer.sourceCitations()).hasSize(1);
                })
                .verifyComplete();
    }

    @Test
    void returnsNoAnswerWhenSelectedSourceDoesNotContainFact() {
        UUID pageId = UUID.randomUUID();
        String query = "What is the billing retry policy?";
        RagQueryRequest request = new RagQueryRequest(query, UUID.randomUUID(), null, null, null, List.of(), List.of(pageId), null, null);
        Document document = new Document(
                "Cafeteria menu: soup and tea are available today.",
                Map.of("source", "Empty Scope", "chunkId", "kb-" + pageId)
        );

        when(knowledgeBaseService.getDocuments(List.of(pageId))).thenReturn(Flux.just(document));
        when(fileContentService.getDocuments(List.of())).thenReturn(Flux.empty());
        when(responseProcessor.stabilizeFinalAnswerFromSources(anyString(), anyList(), eq(query)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        StepVerifier.create(service.answer(request))
                .assertNext(answer -> {
                    org.assertj.core.api.Assertions.assertThat(answer.answer()).contains("\u043d\u0435 \u043d\u0430\u0448\u0435\u043b");
                    org.assertj.core.api.Assertions.assertThat(answer.modelName()).isEqualTo(FastRagAnswerService.FAST_MODEL_NAME);
                })
                .verifyComplete();
    }

    @Test
    void extractsPlanSlaAndOwnerFromIndexedKnowledgeChunk() {
        String query = "What SLA and owner does the Gold plan have?";
        RagQueryRequest request = new RagQueryRequest(query, UUID.randomUUID(), null, null, null, List.of(), List.of(), null, null);
        Document document = new Document(
                "Facts table in prose: plan Bronze has SLA 12 hours and owner Support A; plan Gold has SLA 1 hour and owner Support C.",
                Map.of("source", "Indexed Table Facts", "chunkId", "kb-indexed:p0:c0", "doc_type", "knowledge_page")
        );

        when(factIndexService.lookup(eq(query), eq(12), eq(List.of("knowledge_page", "confluence_page", "external_research"))))
                .thenReturn(reactor.core.publisher.Mono.just(List.of()));
        when(ftsRepository.searchByKeywords(eq(query), eq(4), eq(List.of("knowledge_page", "confluence_page", "external_research"))))
                .thenReturn(reactor.core.publisher.Mono.just(List.of(document)));
        when(responseProcessor.stabilizeFinalAnswerFromSources(anyString(), anyList(), eq(query)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        StepVerifier.create(service.answer(request))
                .assertNext(answer -> {
                    org.assertj.core.api.Assertions.assertThat(answer.answer())
                            .contains("Gold plan")
                            .contains("1 hour")
                            .contains("Support C")
                            .doesNotContain("Bronze");
                    org.assertj.core.api.Assertions.assertThat(answer.modelName()).isEqualTo(FastRagAnswerService.FAST_INDEXED_MODEL_NAME);
                    org.assertj.core.api.Assertions.assertThat(answer.finalPrompt()).isEqualTo(FastRagAnswerService.FAST_INDEXED_PROMPT_MARKER);
                    org.assertj.core.api.Assertions.assertThat(answer.sourceCitations()).hasSize(1);
                })
                .verifyComplete();
    }

    @Test
    void fallsBackWhenIndexedChunkMatchIsWeak() {
        String query = "What SLA and owner does the Gold plan have?";
        RagQueryRequest request = new RagQueryRequest(query, UUID.randomUUID(), null, null, null, List.of(), List.of(), null, null);
        Document document = new Document(
                "Gold badges are decorative and unrelated to support plans.",
                Map.of("source", "Weak Indexed Match", "chunkId", "kb-weak:p0:c0", "doc_type", "knowledge_page")
        );

        when(factIndexService.lookup(eq(query), eq(12), eq(List.of("knowledge_page", "confluence_page", "external_research"))))
                .thenReturn(reactor.core.publisher.Mono.just(List.of()));
        when(ftsRepository.searchByKeywords(eq(query), eq(4), eq(List.of("knowledge_page", "confluence_page", "external_research"))))
                .thenReturn(reactor.core.publisher.Mono.just(List.of(document)));

        StepVerifier.create(service.answer(request))
                .verifyComplete();
    }

    @Test
    void answersIndexedFactLookupBeforeFts() {
        String query = "What SLA and owner does the Gold plan have?";
        RagQueryRequest request = new RagQueryRequest(query, UUID.randomUUID(), null, null, null, List.of(), List.of(), null, null);
        UUID slaFactId = UUID.randomUUID();
        UUID ownerFactId = UUID.randomUUID();
        FastRagFact sla = new FastRagFact(
                slaFactId,
                "kb::gold",
                "Indexed Facts",
                "knowledge_page",
                "7",
                "Gold plan",
                "sla",
                "1 hour",
                1.0,
                "plan Gold has SLA 1 hour and owner Support C",
                0,
                45,
                Map.of("doc_type", "knowledge_page", "page_id", "page-1")
        );
        FastRagFact owner = new FastRagFact(
                ownerFactId,
                "kb::gold",
                "Indexed Facts",
                "knowledge_page",
                "7",
                "Gold plan",
                "owner",
                "Support C",
                1.0,
                "plan Gold has SLA 1 hour and owner Support C",
                0,
                45,
                Map.of("doc_type", "knowledge_page", "page_id", "page-1")
        );

        when(factIndexService.lookup(eq(query), eq(12), eq(List.of("knowledge_page", "confluence_page", "external_research"))))
                .thenReturn(reactor.core.publisher.Mono.just(List.of(sla, owner)));
        when(responseProcessor.stabilizeFinalAnswerFromSources(anyString(), anyList(), eq(query)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        StepVerifier.create(service.answer(request))
                .assertNext(answer -> {
                    org.assertj.core.api.Assertions.assertThat(answer.answer()).isEqualTo("Gold plan: SLA 1 hour, owner Support C.");
                    org.assertj.core.api.Assertions.assertThat(answer.modelName()).isEqualTo(FastRagAnswerService.FAST_FACT_MODEL_NAME);
                    org.assertj.core.api.Assertions.assertThat(answer.finalPrompt()).isEqualTo(FastRagAnswerService.FAST_FACT_PROMPT_MARKER);
                    org.assertj.core.api.Assertions.assertThat(answer.sourceCitations()).hasSize(2);
                    org.assertj.core.api.Assertions.assertThat(answer.sourceCitations().get(0).metadata())
                            .containsEntry("rag_fast_level", FastRagAnswerService.FAST_LEVEL_FACT_INDEX)
                            .containsEntry("source_version", "7");
                })
                .verifyComplete();
    }
}
