package com.svedentsov.qa.tms.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.tms.agent.skills.DocumentLinkConfidenceSkill;
import com.svedentsov.qa.tms.domain.integration.entity.TraceabilityHistory;
import com.svedentsov.qa.tms.domain.integration.entity.TraceabilityLink;
import com.svedentsov.qa.tms.domain.integration.repository.DocumentRegistryRepository;
import com.svedentsov.qa.tms.domain.integration.repository.TraceabilityHistoryRepository;
import com.svedentsov.qa.tms.domain.integration.repository.TraceabilityLinkRepository;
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
import reactor.test.StepVerifier;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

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
}
