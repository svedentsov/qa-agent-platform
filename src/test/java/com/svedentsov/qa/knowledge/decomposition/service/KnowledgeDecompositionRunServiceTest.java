package com.svedentsov.qa.knowledge.decomposition.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.agent.RequirementDecompositionOrchestrator;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRun;
import com.svedentsov.qa.knowledge.decomposition.dto.StartKnowledgeDecompositionRunRequest;
import com.svedentsov.qa.knowledge.decomposition.repository.KnowledgeDecompositionRunRepository;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.web.domain.model.FileMetadata;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class KnowledgeDecompositionRunServiceTest {

    private static final String USERNAME = "qa-user";

    @Mock
    private KnowledgeDecompositionRunRepository runRepository;

    @Mock
    private FileMetadataRepository fileMetadataRepository;

    @Mock
    private KnowledgePageRepository knowledgePageRepository;

    @Mock
    private RequirementDecompositionOrchestrator orchestrator;

    @Mock
    private KnowledgeDecompositionProfileService profileService;

    @Mock
    private SecurityContextAccessor securityContextAccessor;

    private KnowledgeDecompositionRunService service;

    @BeforeEach
    void setUp() {
        service = new KnowledgeDecompositionRunService(
                runRepository,
                fileMetadataRepository,
                knowledgePageRepository,
                orchestrator,
                profileService,
                securityContextAccessor,
                new ObjectMapper());
        when(securityContextAccessor.getCurrentUsername()).thenReturn(Mono.just(USERNAME));
    }

    @Test
    void startRunCreatesQueuedRunAndLaunchesOrchestrator() {
        UUID fileId = UUID.randomUUID();
        UUID spaceId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        FileMetadata file = FileMetadata.builder()
                .id(fileId)
                .userName(USERNAME)
                .fileName("requirements.md")
                .spaceId(spaceId)
                .build();

        when(fileMetadataRepository.findById(fileId)).thenReturn(Mono.just(file));
        when(runRepository.findActiveBySource(KnowledgeDecompositionRun.SOURCE_TYPE_FILE, fileId)).thenReturn(Mono.empty());
        when(runRepository.save(any(KnowledgeDecompositionRun.class))).thenAnswer(invocation -> {
            KnowledgeDecompositionRun run = invocation.getArgument(0);
            run.setId(runId);
            return Mono.just(run);
        });
        when(orchestrator.execute(any(KnowledgeDecompositionRun.class))).thenAnswer(invocation -> {
            KnowledgeDecompositionRun run = invocation.getArgument(0);
            run.setStatus(KnowledgeDecompositionRun.STATUS_COMPLETED);
            return Mono.just(run);
        });

        StepVerifier.create(service.startRun(
                        fileId,
                        new StartKnowledgeDecompositionRunRequest(spaceId)))
                .assertNext(run -> {
                    assertThat(run.id()).isEqualTo(runId);
                    assertThat(run.fileId()).isEqualTo(fileId);
                    assertThat(run.sourceType()).isEqualTo(KnowledgeDecompositionRun.SOURCE_TYPE_FILE);
                    assertThat(run.sourceId()).isEqualTo(fileId);
                    assertThat(run.spaceId()).isEqualTo(spaceId);
                    assertThat(run.status()).isEqualTo(KnowledgeDecompositionRun.STATUS_QUEUED);
                })
                .verifyComplete();

        verify(orchestrator, timeout(1000)).execute(any(KnowledgeDecompositionRun.class));
    }

    @Test
    void startRunReturnsActiveRunWithoutLaunchingDuplicate() {
        UUID fileId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        FileMetadata file = FileMetadata.builder()
                .id(fileId)
                .userName(USERNAME)
                .fileName("requirements.md")
                .build();
        KnowledgeDecompositionRun activeRun = KnowledgeDecompositionRun.builder()
                .id(runId)
                .fileId(fileId)
                .status(KnowledgeDecompositionRun.STATUS_RUNNING)
                .build();

        when(fileMetadataRepository.findById(fileId)).thenReturn(Mono.just(file));
        when(runRepository.findActiveBySource(KnowledgeDecompositionRun.SOURCE_TYPE_FILE, fileId)).thenReturn(Mono.just(activeRun));

        StepVerifier.create(service.startRun(fileId, null))
                .assertNext(run -> {
                    assertThat(run.id()).isEqualTo(runId);
                    assertThat(run.status()).isEqualTo(KnowledgeDecompositionRun.STATUS_RUNNING);
                })
                .verifyComplete();

        verify(orchestrator, never()).execute(any());
    }

    @Test
    void startPageRunCreatesQueuedRunAndLaunchesOrchestrator() {
        UUID pageId = UUID.randomUUID();
        UUID spaceId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        KnowledgePage page = KnowledgePage.builder()
                .id(pageId)
                .title("Existing requirements page")
                .content("User must be able to approve a request.")
                .spaceId(spaceId)
                .build();

        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(page));
        when(runRepository.findActiveBySource(KnowledgeDecompositionRun.SOURCE_TYPE_PAGE, pageId)).thenReturn(Mono.empty());
        when(runRepository.save(any(KnowledgeDecompositionRun.class))).thenAnswer(invocation -> {
            KnowledgeDecompositionRun run = invocation.getArgument(0);
            run.setId(runId);
            return Mono.just(run);
        });
        when(orchestrator.execute(any(KnowledgeDecompositionRun.class))).thenAnswer(invocation -> {
            KnowledgeDecompositionRun run = invocation.getArgument(0);
            run.setStatus(KnowledgeDecompositionRun.STATUS_COMPLETED);
            return Mono.just(run);
        });

        StepVerifier.create(service.startPageRun(
                        pageId,
                        new StartKnowledgeDecompositionRunRequest(spaceId)))
                .assertNext(run -> {
                    assertThat(run.id()).isEqualTo(runId);
                    assertThat(run.fileId()).isNull();
                    assertThat(run.sourceType()).isEqualTo(KnowledgeDecompositionRun.SOURCE_TYPE_PAGE);
                    assertThat(run.sourceId()).isEqualTo(pageId);
                    assertThat(run.spaceId()).isEqualTo(spaceId);
                    assertThat(run.status()).isEqualTo(KnowledgeDecompositionRun.STATUS_QUEUED);
                })
                .verifyComplete();

        verify(orchestrator, timeout(1000)).execute(any(KnowledgeDecompositionRun.class));
    }
}
