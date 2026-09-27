package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushEvaluationContextReader;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.BatchSemanticContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts.EvaluationContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.ClaimedTarget;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PushEvaluatorRerunExecutionContextReaderTest {

    private static final UUID PROJECT_ID = id(1);
    private static final UUID OTHER_PROJECT_ID = id(2);
    private static final UUID SOURCE_RUN_ID = id(3);
    private static final UUID CONTENT_ARTIFACT_RUN_ID = id(4);
    private static final UUID CONTENT_ROW_ID = id(5);
    private static final UUID SOURCE_ROW_ID = id(6);
    private static final UUID SOURCE_ROW_EVALUATION_ID = id(7);
    private static final Instant RETENTION_DEADLINE = Instant.now().plusSeconds(600);
    private static final NormalizedContent CONTENT = new NormalizedContent(
        UUID.randomUUID().toString(),
        UUID.randomUUID().toString()
    );
    private static final String CONTENT_HASH =
        com.svedentsov.qa.pushquality.domain.PushContentFingerprints
            .normalizedContentHash(CONTENT);

    private final PushEvaluationContextReader contexts =
        mock(PushEvaluationContextReader.class);
    private final PushGlobalEvaluatorPort evaluators = mock(PushGlobalEvaluatorPort.class);
    private final PushEvaluatorSavedVersionMaterialFactory materials =
        mock(PushEvaluatorSavedVersionMaterialFactory.class);
    private final PushSemanticTaskContractRegistry taskContracts =
        mock(PushSemanticTaskContractRegistry.class);
    private final PushArtifactStorePort artifacts = mock(PushArtifactStorePort.class);
    private final PushReferenceSnapshotPort referenceSnapshots =
        mock(PushReferenceSnapshotPort.class);
    private final PushReferenceEvaluationEngine referenceEngine =
        mock(PushReferenceEvaluationEngine.class);

    private final PushEvaluatorRerunExecutionContextReader reader =
        new PushEvaluatorRerunExecutionContextReader(
            contexts,
            evaluators,
            materials,
            taskContracts,
            artifacts,
            referenceSnapshots,
            referenceEngine
        );

    @Test
    void readsPinnedContentWithArtifactRunAndAuditContextWithSourceRun() {
        String locator = locator(PROJECT_ID, CONTENT_ARTIFACT_RUN_ID, CONTENT_ROW_ID);
        EvaluationContext context = sourceContext();
        when(artifacts.readContentRevision(
            PROJECT_ID, CONTENT_ARTIFACT_RUN_ID, locator
        )).thenReturn(Mono.just(CONTENT));
        when(contexts.loadCompletedEvaluationContext(PROJECT_ID, SOURCE_RUN_ID))
            .thenReturn(Mono.just(context));
        when(contexts.loadDeterministicRuleIdentities(
            PROJECT_ID, SOURCE_RUN_ID, SOURCE_ROW_EVALUATION_ID
        )).thenReturn(Mono.just(List.of()));
        when(referenceSnapshots.findBoundToRun(PROJECT_ID, SOURCE_RUN_ID))
            .thenReturn(Mono.empty());

        SemanticContentItem item = reader.loadItem(target(locator)).block();

        assertThat(item).isNotNull();
        assertThat(item.contentHash()).isEqualTo(CONTENT_HASH);
        assertThat(item.title()).isEqualTo(CONTENT.title());
        verify(artifacts).readContentRevision(
            PROJECT_ID, CONTENT_ARTIFACT_RUN_ID, locator
        );
        verify(contexts).loadCompletedEvaluationContext(PROJECT_ID, SOURCE_RUN_ID);
    }

    @Test
    void rejectsWrongProjectAndMalformedPinnedLocatorsBeforeArtifactRead() {
        List<String> invalidLocators = List.of(
            locator(OTHER_PROJECT_ID, CONTENT_ARTIFACT_RUN_ID, CONTENT_ROW_ID),
            "pushquality://projects/" + PROJECT_ID + "/runs/"
                + CONTENT_ARTIFACT_RUN_ID + "/normalized/not-a-row-id"
        );

        for (String locator : invalidLocators) {
            StepVerifier.create(reader.loadItem(target(locator)))
                .expectErrorMatches(error -> error instanceof IllegalStateException
                    && error.getMessage().contains(
                        "immutable evaluator rerun source context is unavailable"
                    ))
                .verify();
        }

        verifyNoInteractions(artifacts, contexts, referenceSnapshots);
    }

    private static EvaluationContext sourceContext() {
        EvaluationContext context = mock(EvaluationContext.class);
        BatchSemanticContext semantic = mock(BatchSemanticContext.class);
        when(context.projectId()).thenReturn(PROJECT_ID);
        when(context.runId()).thenReturn(SOURCE_RUN_ID);
        when(context.batchSemantic()).thenReturn(semantic);
        when(semantic.retentionDeadline()).thenReturn(RETENTION_DEADLINE);
        return context;
    }

    private static ClaimedTarget target(String locator) {
        Instant now = Instant.now();
        return new ClaimedTarget(
            id(10),
            id(11),
            PROJECT_ID,
            SOURCE_RUN_ID,
            SOURCE_ROW_ID,
            SOURCE_ROW_EVALUATION_ID,
            id(12),
            locator,
            CONTENT_HASH,
            1,
            "CHECK_CLARITY",
            id(13),
            1,
            "a".repeat(64),
            id(14),
            "b".repeat(64),
            now.plusSeconds(600),
            1,
            "rerun-worker",
            id(15),
            now.plusSeconds(60)
        );
    }

    private static String locator(UUID projectId, UUID runId, UUID rowId) {
        return "pushquality://projects/" + projectId + "/runs/" + runId
            + "/normalized/" + rowId;
    }

    private static UUID id(long value) {
        return new UUID(0L, value);
    }
}
