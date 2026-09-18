package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.integration.platform.scoring.PushSoftScoringAdapter;

import com.svedentsov.qa.agentops.domain.scoring.service.HardGateEvaluator;
import com.svedentsov.qa.agentops.domain.scoring.service
        .MetricAggregationService;
import com.svedentsov.qa.agentops.domain.scoring.service
        .MetricNormalizationService;
import com.svedentsov.qa.agentops.domain.scoring.service
        .MetricThresholdEvaluator;
import com.svedentsov.qa.agentops.domain.scoring.service.ScoringEngine;
import com.svedentsov.qa.agentops.domain.scoring.service.VerdictResolver;
import com.svedentsov.qa.pushquality.application.port.artifact
        .PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation
        .PushEvaluationRepositoryPort;
import com.svedentsov.qa.pushquality.application.port.identity
        .PushRecipientHasher;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts
        .Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .InputSchemaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .PublishedProfile;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .BatchSemanticContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPersistenceContracts
        .EvaluationContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .RowEvaluationStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts
        .SemanticState;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer
        .CorpusRow;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
        .NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .Completion;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .Resource;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticCompletion;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .SemanticVersionSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts
        .StageFailure;
import com.svedentsov.qa.pushquality.infrastructure
        .ApacheCommonsPushCsvParser;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PushRowEvaluationProcessorTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "73000000-0000-0000-0000-000000000001"
    );
    private static final UUID RUN_ID = UUID.fromString(
            "73000000-0000-0000-0000-000000000002"
    );
    private static final UUID ROOT_RUN_ID = UUID.fromString(
            "73000000-0000-0000-0000-000000000003"
    );
    private static final UUID ROW_ID = UUID.fromString(
            "73000000-0000-0000-0000-000000000004"
    );
    private static final UUID OTHER_ROW_ID = UUID.fromString(
            "73000000-0000-0000-0000-000000000005"
    );
    private static final UUID THIRD_ROW_ID = UUID.fromString(
            "73000000-0000-0000-0000-000000000012"
    );
    private static final UUID EVALUATION_ID = UUID.fromString(
            "73000000-0000-0000-0000-000000000006"
    );
    private static final UUID CONTENT_REVISION_ID = UUID.fromString(
            "73000000-0000-0000-0000-000000000007"
    );
    private static final Instant NOW =
            Instant.parse("2026-07-29T09:00:00Z");
    private static final String RAW_RECIPIENT = "recipient-secret-42";
    private static final String USER_ID_HMAC = "a".repeat(64);
    private static final String CONFIG_FINGERPRINT = "b".repeat(64);
    private static final NormalizedContent CONTENT = new NormalizedContent(
            "Safe campaign title",
            "Safe campaign message",
            "First insight",
            "First context"
    );
    private static final String CONTENT_HASH =
            PushContentFingerprints.normalizedContentHash(CONTENT);

    @Test
    void keepsRecipientPrivateWithoutTreatingRepeatedRecipientAsViolation() {
        Completion miss = process(SemanticCachePolicy.ALLOW_REUSE);
        Completion bypassed = process(SemanticCachePolicy.BYPASS);

        assertThat(miss.cacheStatus()).isEqualTo(CacheStatus.MISS);
        assertThat(bypassed.cacheStatus())
                .isEqualTo(CacheStatus.BYPASSED);
        assertThat(miss.evaluation().findings())
                .extracting(finding -> finding.ruleCode())
                .contains(
                        "EXACT_CONTENT_DUPLICATE"
                )
                .doesNotContain("RECIPIENT_ID_EXPOSED")
                .doesNotContain("DUPLICATE_RECIPIENT");
        assertThat(miss.evaluation().decision().verdict())
                .isEqualTo(Verdict.REVIEW);
        assertThat(miss.semantic().state())
                .isEqualTo(SemanticState.PARTIAL);
        assertThat(miss.semantic().acceptedFindingCount()).isZero();
        assertThat(miss.semantic().freshVerificationRequired()).isTrue();
        assertThat(miss.semantic().failureCode())
                .isEqualTo(
                        PushRowSemanticRuntimeService.RUNTIME_UNAVAILABLE
                );
        assertThat(miss.evaluation().decision()
                .deterministicHardGateCount()).isZero();
        assertThat(miss.evaluation().userIdHmac())
                .isEqualTo(USER_ID_HMAC);
        assertThat(miss.toString()).doesNotContain(RAW_RECIPIENT);
    }

    @Test
    void propagatesUnexpectedSemanticFailureForWholeRowRetry() {
        assertThatThrownBy(() -> process(
            SemanticCachePolicy.BYPASS,
            Mono.error(new IllegalStateException("transient runtime failure"))
        )).isInstanceOf(StageFailure.class)
            .satisfies(error -> {
                StageFailure failure = (StageFailure) error;
                assertThat(failure.failureCode()).isEqualTo(
                    "ROW_EVALUATION_PROCESSING_FAILED"
                );
                assertThat(failure.retryable()).isTrue();
            });
    }

    @Test
    void reportsMissingTerminalSourceContextBeforeSemanticExecution() {
        PushArtifactStorePort artifacts = mock(PushArtifactStorePort.class);
        PushEvaluationRepositoryPort repository = mock(
                PushEvaluationRepositoryPort.class
        );
        PushRecipientHasher recipientHasher = mock(PushRecipientHasher.class);
        PushRowSemanticRuntimeService semanticRuntime = mock(
                PushRowSemanticRuntimeService.class
        );
        PushReferenceSnapshotPort referenceSnapshots = mock(
                PushReferenceSnapshotPort.class
        );
        when(repository.loadCompletedEvaluationContext(
                PROJECT_ID,
                RUN_ID
        )).thenReturn(Mono.empty());
        when(repository.loadCorpusRows(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(List.of()));
        when(artifacts.readContentRevision(
                PROJECT_ID,
                RUN_ID,
                "private/row-revision.enc"
        )).thenReturn(Mono.just(CONTENT));
        when(referenceSnapshots.findBoundToRun(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.empty());
        var processor = new PushRowEvaluationProcessor(
                artifacts,
                new ApacheCommonsPushCsvParser(),
                repository,
                recipientHasher,
                new PushDeterministicRuleEngine(List.of()),
                aggregator(),
                semanticRuntime,
                referenceSnapshots,
                new PushReferenceEvaluationEngine(),
                Clock.fixed(NOW, ZoneOffset.UTC)
        );

        assertThatThrownBy(() -> processor.process(
                job(SemanticCachePolicy.BYPASS)
        ).block())
                .isInstanceOf(StageFailure.class)
                .satisfies(error -> {
                    StageFailure failure = (StageFailure) error;
                    assertThat(failure.failureCode()).isEqualTo(
                            "ROW_EVALUATION_CONTEXT_NOT_FOUND"
                    );
                    assertThat(failure.retryable()).isFalse();
                });
        verify(repository).loadCompletedEvaluationContext(
                PROJECT_ID,
                RUN_ID
        );
        verifyNoInteractions(semanticRuntime);
    }

    private static Completion process(SemanticCachePolicy policy) {
        return process(
            policy,
            Mono.just(SemanticCompletion.partial(
                null,
                PushRowSemanticRuntimeService
                    .INITIAL_PROMPT_SET_VERSION,
                com.svedentsov.qa.pushquality.domain
                    .PushSemanticRubricContracts
                    .REGISTRY_VERSION,
                PushSemanticOllamaCapabilityProbe.PROFILE_VERSION,
                null,
                PushRowSemanticRuntimeService.RUNTIME_UNAVAILABLE
            ))
        );
    }

    private static Completion process(
        SemanticCachePolicy policy,
        Mono<SemanticCompletion> semanticResult
    ) {
        PushArtifactStorePort artifacts = mock(PushArtifactStorePort.class);
        PushEvaluationRepositoryPort repository = mock(
                PushEvaluationRepositoryPort.class
        );
        PushRecipientHasher recipientHasher = mock(PushRecipientHasher.class);
        PushRowSemanticRuntimeService semanticRuntime =
                mock(PushRowSemanticRuntimeService.class);
        PushReferenceSnapshotPort referenceSnapshots = mock(
                PushReferenceSnapshotPort.class
        );
        EvaluationContext context = context();
        List<CorpusRow> corpus = List.of(
                new CorpusRow(
                        ROW_ID,
                        1,
                        USER_ID_HMAC,
                        CONTENT_HASH
                ),
                new CorpusRow(
                        OTHER_ROW_ID,
                        2,
                        USER_ID_HMAC,
                        "d".repeat(64)
                ),
                new CorpusRow(
                        THIRD_ROW_ID,
                        3,
                        "e".repeat(64),
                        CONTENT_HASH
                )
        );
        when(repository.loadCompletedEvaluationContext(
                PROJECT_ID,
                RUN_ID
        ))
                .thenReturn(Mono.just(context));
        when(repository.loadCorpusRows(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(corpus));
        when(artifacts.readContentRevision(
                PROJECT_ID,
                RUN_ID,
                "private/row-revision.enc"
        )).thenReturn(Mono.just(CONTENT));
        when(referenceSnapshots.findBoundToRun(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.empty());
        when(artifacts.streamSource(
                eq(PROJECT_ID),
                eq(RUN_ID),
                any()
        )).thenReturn(Flux.just(
                DefaultDataBufferFactory.sharedInstance.wrap(
                        csv().getBytes(StandardCharsets.UTF_8)
                )
        ));
        when(recipientHasher.hash(PROJECT_ID, RAW_RECIPIENT))
                .thenReturn(USER_ID_HMAC);
        when(semanticRuntime.evaluate(
                any(PushSemanticEvaluationRequest.class),
                eq(CONTENT),
                any(),
                any()
        ))
                .thenReturn(semanticResult);
        var processor = new PushRowEvaluationProcessor(
                artifacts,
                new ApacheCommonsPushCsvParser(),
                repository,
                recipientHasher,
                new PushDeterministicRuleEngine(List.of()),
                aggregator(),
                semanticRuntime,
                referenceSnapshots,
                new PushReferenceEvaluationEngine(),
                Clock.fixed(NOW, ZoneOffset.UTC)
        );

        Completion completion = processor.process(job(policy)).block();
        verify(repository).loadCompletedEvaluationContext(
                PROJECT_ID,
                RUN_ID
        );
        var request = org.mockito.ArgumentCaptor.forClass(
                PushSemanticEvaluationRequest.class
        );
        verify(semanticRuntime).evaluate(
                request.capture(),
                eq(CONTENT),
                any(),
                any()
        );
        assertThat(request.getValue().profileRuntime())
                .isSameAs(context.batchSemantic().profileRuntime());
        assertThat(request.getValue().campaignContext())
                .isEqualTo("Три отправки за семь дней");
        assertThat(completion).isNotNull();
        assertThat(completion.completedAt()).isEqualTo(NOW);
        assertThat(completion.evaluation().contentHash())
                .isEqualTo(CONTENT_HASH);
        return completion;
    }

    private static EvaluationContext context() {
        ProfileRuntimeSnapshot profileRuntime = profileRuntime();
        SemanticVersionSnapshot semanticVersions =
                new SemanticVersionSnapshot(
                        PushRowSemanticRuntimeService
                                .INITIAL_PROMPT_SET_VERSION,
                        com.svedentsov.qa.pushquality.domain
                                .PushSemanticRubricContracts
                                .REGISTRY_VERSION,
                        PushSemanticOllamaCapabilityProbe.PROFILE_VERSION,
                        "c".repeat(64)
                );
        return new EvaluationContext(
                RUN_ID,
                PROJECT_ID,
                ROOT_RUN_ID,
                null,
                com.svedentsov.qa.pushquality.domain
                        .PushEvaluationContracts.RunType.INITIAL,
                "owner-1",
                InputSchemaSnapshot.v2(),
                3,
                1,
                CONFIG_FINGERPRINT,
                NOW.minusSeconds(60),
                null,
                new BatchSemanticContext(
                        UUID.fromString(
                                "73000000-0000-0000-0000-000000000010"
                        ),
                        NOW.plusSeconds(3_600),
                        SemanticCachePolicy.ALLOW_REUSE,
                        semanticVersions,
                        profileRuntime,
                        "Три отправки за семь дней"
                )
        );
    }

    private static ProfileRuntimeSnapshot profileRuntime() {
        UUID profileId = UUID.fromString(
                "73000000-0000-0000-0000-000000000008"
        );
        UUID familyId = UUID.fromString(
                "73000000-0000-0000-0000-000000000009"
        );
        PublishedProfile profile = new PublishedProfile(
                profileId,
                PROJECT_ID,
                familyId,
                1,
                "PUBLISHED",
                com.svedentsov.qa.pushquality.domain
                        .PushEvaluationProfileSchemaCatalog.CURRENT,
                CONFIG_FINGERPRINT,
                "ADVISORY",
                true,
                null
        );
        var bindings = List.of(new com.svedentsov.qa.pushquality.domain
                .PushEvaluatorProfileContracts.EvaluatorBinding(
                "TOV_TITLE_LENGTH",
                "TONE_OF_VOICE",
                com.svedentsov.qa.pushquality.domain
                        .PushSemanticRubricContracts.SemanticTaskType
                        .CONFIGURABLE_EVALUATOR_EXECUTE,
                UUID.fromString(
                        "73000000-0000-0000-0000-000000000011"
                ),
                1,
                "d".repeat(64),
                Map.of(),
                "prompt-v1",
                "e".repeat(64)
        ));
        var runtimeConfiguration = com.svedentsov.qa.pushquality.domain
                .PushEvaluatorProfileContracts.RuntimeConfiguration
                .from(profile)
                .withEvaluatorPromptLineage(
                        com.svedentsov.qa.pushquality.domain
                                .PushEvaluatorProfileContracts
                                .EvaluatorPromptLineage.materialized(
                                        bindings,
                                        "f".repeat(64)
                                )
                );
        var publication = new PushEvaluatorProfilePublicationCompiler()
                .compileBindings(
                        PROJECT_ID,
                        profileId,
                        1,
                        bindings,
                        runtimeConfiguration,
                        NOW.minusSeconds(60)
                );
        return new ProfileRuntimeSnapshot(
                "push-profile-run-lineage-v1",
                profileId,
                familyId,
                1,
                profile.profileSchemaVersion(),
                CONFIG_FINGERPRINT,
                "ADVISORY",
                "ADVISORY",
                NOW.minusSeconds(60),
                null,
                publication,
                java.util.Map.of()
        );
    }

    private static ClaimedJob job(SemanticCachePolicy policy) {
        Resource resource = new Resource(
                EVALUATION_ID,
                RUN_ID,
                ROW_ID,
                ROW_ID,
                UUID.randomUUID(),
                2,
                RowEvaluationStatus.EVALUATING,
                false,
                policy,
                CacheStatus.MISS,
                5,
                1,
                0
        );
        return new ClaimedJob(
                PROJECT_ID,
                ROOT_RUN_ID,
                resource,
                1,
                USER_ID_HMAC,
                CONTENT_HASH,
                CONTENT_REVISION_ID,
                RUN_ID,
                "private/row-revision.enc",
                1,
                PushDeterministicRuleEngine.RULE_SET_VERSION,
                CONFIG_FINGERPRINT,
                PushRowSemanticRuntimeService
                        .INITIAL_PROMPT_SET_VERSION,
                com.svedentsov.qa.pushquality.domain
                        .PushSemanticRubricContracts.REGISTRY_VERSION,
                PushSemanticOllamaCapabilityProbe.PROFILE_VERSION,
                "c".repeat(64),
                UUID.randomUUID(),
                NOW.plusSeconds(3_600),
                "worker-1",
                UUID.randomUUID(),
                NOW.plusSeconds(60),
                1,
                1
        );
    }

    private static PushEvaluationAggregator aggregator() {
        MetricThresholdEvaluator thresholds =
                new MetricThresholdEvaluator();
        ScoringEngine engine = new ScoringEngine(
                new MetricNormalizationService(),
                new MetricAggregationService(),
                new HardGateEvaluator(thresholds),
                thresholds,
                new VerdictResolver(
                        BigDecimal.valueOf(80),
                        BigDecimal.valueOf(65),
                        BigDecimal.ZERO
                )
        );
        return new PushEvaluationAggregator(
                new PushSoftScoringAdapter(engine)
        );
    }

    private static String csv() {
        return """
                id,insight_title,insight_description,push_title,push_text
                recipient-secret-42,First insight,First context,Safe campaign title,Safe campaign message
                recipient-secret-42,Second insight,Second context,Other title,Other message
                recipient-other,First insight,First context,Safe campaign title,Safe campaign message
                """;
    }
}
