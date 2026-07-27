package com.svedentsov.qa.tms.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.tms.agent.skills.DocumentLinkConfidenceSkill;
import com.svedentsov.qa.tms.domain.integration.entity.DocumentRegistry;
import com.svedentsov.qa.tms.domain.integration.entity.TraceabilityHistory;
import com.svedentsov.qa.tms.domain.integration.entity.TraceabilityLink;
import com.svedentsov.qa.tms.domain.integration.repository.DocumentRegistryRepository;
import com.svedentsov.qa.tms.domain.integration.repository.TraceabilityHistoryRepository;
import com.svedentsov.qa.tms.domain.integration.repository.TraceabilityLinkRepository;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class TraceabilityServiceTest {

    @Mock
    private TraceabilityLinkRepository linkRepository;

    @Mock
    private DocumentRegistryRepository documentRepository;

    @Mock
    private TraceabilityHistoryRepository historyRepository;

    @Mock
    private FileMetadataRepository fileMetadataRepository;

    @Mock
    private KnowledgePageRepository knowledgePageRepository;

    @Mock
    private TestCaseRepository testCaseRepository;

    @Mock
    private DocumentLinkConfidenceSkill confidenceSkill;

    @Captor
    private ArgumentCaptor<TraceabilityHistory> historyCaptor;

    private TraceabilityService traceabilityService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        traceabilityService = new TraceabilityService(
                linkRepository,
                documentRepository,
                historyRepository,
                fileMetadataRepository,
                knowledgePageRepository,
                testCaseRepository,
                confidenceSkill,
                objectMapper
        );
    }

    @Test
    void shouldStorePreviousConfidenceInHistory() {
        UUID linkId = UUID.randomUUID();
        TraceabilityLink link = TraceabilityLink.builder()
                .id(linkId)
                .confidence(0.25f)
                .createdBy("qa")
                .build();

        when(linkRepository.findById(linkId)).thenReturn(Mono.just(link));
        when(linkRepository.save(any(TraceabilityLink.class))).thenReturn(Mono.just(link));
        when(historyRepository.save(any(TraceabilityHistory.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(traceabilityService.updateLinkConfidence(linkId, 0.9f, "manual-update"))
                .assertNext(updated -> assertEquals(0.9f, updated.getConfidence()))
                .verifyComplete();

        verify(historyRepository).save(historyCaptor.capture());
        TraceabilityHistory history = historyCaptor.getValue();
        assertNotNull(history.getOldValues());

        Map<String, Object> oldValues = assertDoesNotThrow(() -> objectMapper.readValue(
                history.getOldValues().asString(),
                new TypeReference<>() {
                }
        ));
        assertEquals(0.25d, ((Number) oldValues.get("oldConfidence")).doubleValue());
    }

    @Test
    void shouldTrackPreviousConfidenceForEachUpdate() {
        UUID linkId = UUID.randomUUID();
        TraceabilityLink link = TraceabilityLink.builder()
                .id(linkId)
                .confidence(0.2f)
                .createdBy("qa")
                .build();

        when(linkRepository.findById(linkId)).thenReturn(Mono.just(link));
        when(linkRepository.save(any(TraceabilityLink.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(historyRepository.save(any(TraceabilityHistory.class))).thenAnswer(invocation -> {
            TraceabilityHistory entry = invocation.getArgument(0);
            return Mono.just(entry);
        });

        StepVerifier.create(traceabilityService.updateLinkConfidence(linkId, 0.6f, "first"))
                .expectNextCount(1)
                .verifyComplete();

        StepVerifier.create(traceabilityService.updateLinkConfidence(linkId, 0.9f, "second"))
                .expectNextCount(1)
                .verifyComplete();

        verify(historyRepository, org.mockito.Mockito.times(2)).save(historyCaptor.capture());
        assertEquals(2, historyCaptor.getAllValues().size());

        Number firstOldConfidence = (Number) assertDoesNotThrow(() -> objectMapper.readValue(
                historyCaptor.getAllValues().get(0).getOldValues().asString(),
                new TypeReference<Map<String, Object>>() {
                }
        )).get("oldConfidence");
        Number secondOldConfidence = (Number) assertDoesNotThrow(() -> objectMapper.readValue(
                historyCaptor.getAllValues().get(1).getOldValues().asString(),
                new TypeReference<Map<String, Object>>() {
                }
        )).get("oldConfidence");

        assertEquals(0.2d, firstOldConfidence.doubleValue());
        assertEquals(0.6d, secondOldConfidence.doubleValue());
    }

    @Test
    void shouldRejectMissingKnowledgePageBeforeCreatingRegistryDocument() {
        UUID testCaseId = UUID.randomUUID();
        UUID knowledgePageId = UUID.randomUUID();

        when(testCaseRepository.findById(testCaseId)).thenReturn(Mono.just(new TestCase()));
        when(knowledgePageRepository.findById(knowledgePageId)).thenReturn(Mono.empty());

        StepVerifier.create(traceabilityService.linkTestCaseToKnowledgePage(
                        testCaseId,
                        knowledgePageId,
                        TraceabilityLink.LinkType.DERIVED_FROM,
                        "qa-platform-owner"))
                .expectErrorMatches(error ->
                        error.getMessage().equals("Страница базы знаний не найдена: " + knowledgePageId))
                .verify();

        verifyNoInteractions(documentRepository, linkRepository, historyRepository);
    }

    @Test
    void shouldRejectMissingTestCaseBeforeCreatingKnowledgeLink() {
        UUID testCaseId = UUID.randomUUID();
        UUID knowledgePageId = UUID.randomUUID();

        when(testCaseRepository.findById(testCaseId)).thenReturn(Mono.empty());
        when(knowledgePageRepository.findById(knowledgePageId))
                .thenReturn(Mono.just(KnowledgePage.builder()
                        .id(knowledgePageId)
                        .title("Требование")
                        .content("Содержимое")
                        .build()));

        StepVerifier.create(traceabilityService.linkTestCaseToKnowledgePage(
                        testCaseId,
                        knowledgePageId,
                        TraceabilityLink.LinkType.DERIVED_FROM,
                        "qa-platform-owner"))
                .expectErrorMatches(error ->
                        error.getMessage().equals("Тест-кейс не найден: " + testCaseId))
                .verify();

        verifyNoInteractions(documentRepository, linkRepository, historyRepository);
    }

    @Test
    void shouldCreateOneUniversalLinkForValidKnowledgePage() {
        UUID testCaseId = UUID.randomUUID();
        UUID knowledgePageId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        UUID linkId = UUID.randomUUID();
        TestCase testCase = new TestCase();
        KnowledgePage page = KnowledgePage.builder()
                .id(knowledgePageId)
                .title("Ограничение количества")
                .content("Не более 37 единиц")
                .build();
        DocumentRegistry document = DocumentRegistry.builder()
                .id(documentId)
                .externalId(knowledgePageId.toString())
                .title(page.getTitle())
                .sourceSystem(DocumentRegistry.SourceSystem.KNOWLEDGE_BASE)
                .documentType(DocumentRegistry.DocumentType.REQUIREMENT)
                .createdBy("qa-platform-owner")
                .build();

        when(testCaseRepository.findById(testCaseId)).thenReturn(Mono.just(testCase));
        when(knowledgePageRepository.findById(knowledgePageId)).thenReturn(Mono.just(page));
        when(documentRepository.findByExternalIdAndSourceSystem(
                knowledgePageId.toString(), DocumentRegistry.SourceSystem.KNOWLEDGE_BASE))
                .thenReturn(Mono.empty());
        when(documentRepository.save(any(DocumentRegistry.class))).thenReturn(Mono.just(document));
        when(documentRepository.findById(documentId)).thenReturn(Mono.just(document));
        when(linkRepository.findActiveLink(
                TraceabilityLink.EntityType.TEST_CASE,
                testCaseId,
                TraceabilityLink.EntityType.DOCUMENT,
                documentId,
                TraceabilityLink.LinkType.DERIVED_FROM))
                .thenReturn(Mono.empty());
        when(linkRepository.save(any(TraceabilityLink.class))).thenAnswer(invocation -> {
            TraceabilityLink link = invocation.getArgument(0);
            link.setId(linkId);
            return Mono.just(link);
        });
        when(historyRepository.save(any(TraceabilityHistory.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(traceabilityService.linkTestCaseToKnowledgePage(
                        testCaseId,
                        knowledgePageId,
                        TraceabilityLink.LinkType.DERIVED_FROM,
                        "qa-platform-owner"))
                .assertNext(link -> {
                    assertEquals(linkId, link.getId());
                    assertEquals(testCaseId, link.getSourceEntityId());
                    assertEquals(documentId, link.getTargetEntityId());
                })
                .verifyComplete();

        verify(linkRepository).save(any(TraceabilityLink.class));
        verify(historyRepository).save(any(TraceabilityHistory.class));
    }

    @Test
    void shouldReturnExistingLinkWithoutCreatingDuplicate() {
        UUID testCaseId = UUID.randomUUID();
        UUID knowledgePageId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        TestCase testCase = new TestCase();
        KnowledgePage page = KnowledgePage.builder()
                .id(knowledgePageId)
                .title("Требование")
                .content("Содержимое")
                .build();
        DocumentRegistry document = DocumentRegistry.builder()
                .id(documentId)
                .externalId(knowledgePageId.toString())
                .title(page.getTitle())
                .sourceSystem(DocumentRegistry.SourceSystem.KNOWLEDGE_BASE)
                .documentType(DocumentRegistry.DocumentType.REQUIREMENT)
                .build();
        TraceabilityLink existing = TraceabilityLink.builder()
                .id(UUID.randomUUID())
                .sourceEntityType(TraceabilityLink.EntityType.TEST_CASE)
                .sourceEntityId(testCaseId)
                .targetEntityType(TraceabilityLink.EntityType.DOCUMENT)
                .targetEntityId(documentId)
                .linkType(TraceabilityLink.LinkType.DERIVED_FROM)
                .createdBy("qa-platform-owner")
                .build();

        when(testCaseRepository.findById(testCaseId)).thenReturn(Mono.just(testCase));
        when(knowledgePageRepository.findById(knowledgePageId)).thenReturn(Mono.just(page));
        when(documentRepository.findByExternalIdAndSourceSystem(
                knowledgePageId.toString(), DocumentRegistry.SourceSystem.KNOWLEDGE_BASE))
                .thenReturn(Mono.just(document));
        when(documentRepository.findById(documentId)).thenReturn(Mono.just(document));
        when(linkRepository.findActiveLink(
                TraceabilityLink.EntityType.TEST_CASE,
                testCaseId,
                TraceabilityLink.EntityType.DOCUMENT,
                documentId,
                TraceabilityLink.LinkType.DERIVED_FROM))
                .thenReturn(Mono.just(existing));

        StepVerifier.create(traceabilityService.linkTestCaseToKnowledgePage(
                        testCaseId,
                        knowledgePageId,
                        TraceabilityLink.LinkType.DERIVED_FROM,
                        "qa-platform-owner"))
                .expectNext(existing)
                .verifyComplete();

        verify(linkRepository, never()).save(any(TraceabilityLink.class));
        verifyNoInteractions(historyRepository);
    }

    @Test
    void shouldResolveReverseKnowledgePageLinksFromUniversalTraceability() {
        UUID knowledgePageId = UUID.randomUUID();
        UUID testCaseId = UUID.randomUUID();
        UUID documentId = UUID.randomUUID();
        DocumentRegistry document = DocumentRegistry.builder()
                .id(documentId)
                .externalId(knowledgePageId.toString())
                .sourceSystem(DocumentRegistry.SourceSystem.KNOWLEDGE_BASE)
                .build();
        TraceabilityLink link = TraceabilityLink.builder()
                .id(UUID.randomUUID())
                .sourceEntityType(TraceabilityLink.EntityType.TEST_CASE)
                .sourceEntityId(testCaseId)
                .targetEntityType(TraceabilityLink.EntityType.DOCUMENT)
                .targetEntityId(documentId)
                .linkType(TraceabilityLink.LinkType.DERIVED_FROM)
                .build();

        when(knowledgePageRepository.findById(knowledgePageId))
                .thenReturn(Mono.just(KnowledgePage.builder()
                        .id(knowledgePageId)
                        .title("Требование")
                        .content("Содержимое")
                        .build()));
        when(documentRepository.findByExternalIdAndSourceSystem(
                knowledgePageId.toString(), DocumentRegistry.SourceSystem.KNOWLEDGE_BASE))
                .thenReturn(Mono.just(document));
        when(linkRepository.findIncomingLinks(TraceabilityLink.EntityType.DOCUMENT, documentId))
                .thenReturn(Flux.just(link));

        StepVerifier.create(traceabilityService.getKnowledgePageIncomingLinks(knowledgePageId))
                .assertNext(result -> {
                    assertEquals(link, result.link());
                    assertEquals(testCaseId, result.testCaseId());
                })
                .verifyComplete();
    }
}
