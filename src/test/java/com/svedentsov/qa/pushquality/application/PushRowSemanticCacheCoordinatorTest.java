package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.EvaluationCommand;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.StageReceipt;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.StageStatus;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialResultValidator.GroundedInitialStage;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialResultValidator.ValidatedInitialStages;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticRemediationResultValidator
        .ValidatedRemediationStages;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticVerificationResultValidator
        .ValidatedVerificationStages;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimExtractOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageRelationOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneSafetyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.pushquality.infrastructure
        .BoundedInMemoryPushSemanticCache;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushRowSemanticCacheCoordinatorTest {

    private static final UUID PROJECT_ID =
            UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID RUN_ID =
            UUID.fromString("20000000-0000-0000-0000-000000000002");
    private static final UUID ROW_EVALUATION_ID =
            UUID.fromString("30000000-0000-0000-0000-000000000003");
    private static final UUID APPROVAL_ID =
            UUID.fromString("40000000-0000-0000-0000-000000000004");
    private static final Instant NOW =
            Instant.parse("2026-07-29T12:00:00Z");
    private static final Instant DEADLINE =
            Instant.parse("2026-07-30T12:00:00Z");
    private static final String CONTENT_HASH = "1".repeat(64);
    private static final String CONFIG_FINGERPRINT = "2".repeat(64);
    private static final String MODEL_FINGERPRINT = "3".repeat(64);

    @Test
    void admitsOnlyCompletedValidatedStagesAndThenReusesExactKeys() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        try (BoundedInMemoryPushSemanticCache storage =
                     new BoundedInMemoryPushSemanticCache(
                             16,
                             4,
                             Duration.ofMinutes(15),
                             clock
                     )) {
            PushSemanticCacheService cache =
                    new PushSemanticCacheService(
                            storage,
                            clock
                    );
            PushSemanticEvaluationFingerprintFactory fingerprints =
                    new PushSemanticEvaluationFingerprintFactory();
            PushRowSemanticCacheCoordinator coordinator =
                    new PushRowSemanticCacheCoordinator(
                            cache,
                            fingerprints
                    );
            SemanticContentItem item = item();
            Map<SemanticTaskType, PushSemanticBatchVersions> versions =
                    versions();
            List<GroundedInitialStage> stages = new ArrayList<>();
            int ordinal = 0;
            for (SemanticTaskType taskType : List.of(
                    SemanticTaskType.CLAIM_EXTRACT,
                    SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                    SemanticTaskType.TONE_SAFETY_CLASSIFY
            )) {
                ordinal++;
                ContentTaskInput input = new ContentTaskInput(
                        taskType,
                        List.of(item)
                );
                PushSemanticBatchAccess access = access(
                        taskType,
                        input,
                        versions.get(taskType),
                        ordinal
                );
                PushSemanticTaskOutput output = noFindings(
                        taskType,
                        item
                );
                var grounded = new PushEvidenceGroundingValidator()
                        .validate(new PushSemanticOutputValidator()
                                .validate(access, input, output));
                String outputFingerprint =
                        PushSemanticOutputFingerprint.digest(output);
                String evaluationFingerprint =
                        fingerprints.create(access, input).digest();
                StageReceipt receipt = new StageReceipt(
                        id(10 + ordinal),
                        access.semanticBatchId(),
                        taskType,
                        access,
                        StageStatus.STORED,
                        id(20 + ordinal),
                        outputFingerprint,
                        "4".repeat(64),
                        "4".repeat(64),
                        "5".repeat(64),
                        1,
                        false,
                        true,
                        CacheStatus.MISS,
                        evaluationFingerprint,
                        null,
                        null,
                        null,
                        false
                );
                stages.add(new GroundedInitialStage(
                        receipt,
                        grounded
                ));
            }
            EvaluationCommand command = new EvaluationCommand(
                    PROJECT_ID,
                    RUN_ID,
                    ROW_EVALUATION_ID,
                    APPROVAL_ID,
                    CONFIG_FINGERPRINT,
                    item,
                    versions,
                    DEADLINE,
                    SemanticCachePolicy.ALLOW_REUSE
            );

            var completion = coordinator.admitCompleted(
                    command,
                    new ValidatedInitialStages(stages),
                    new ValidatedVerificationStages(List.of()),
                    new ValidatedRemediationStages(List.of())
            );

            assertThat(completion.cacheStatus())
                    .isEqualTo(CacheStatus.MISS);
            assertThat(completion.validatedStageCount()).isEqualTo(3);
            assertThat(completion.admittedStageCount()).isEqualTo(3);
            for (GroundedInitialStage stage : stages) {
                ContentTaskInput input = (ContentTaskInput) stage
                        .grounded()
                        .validated()
                        .input();
                assertThat(cache.lookup(
                        SemanticCachePolicy.ALLOW_REUSE,
                        fingerprints.create(
                                stage.receipt().access(),
                                input
                        )
                ).status()).isEqualTo(CacheStatus.REUSED);
                assertThat(cache.lookup(
                        SemanticCachePolicy.BYPASS,
                        fingerprints.create(
                                stage.receipt().access(),
                                input
                        )
                ).status()).isEqualTo(CacheStatus.BYPASSED);
            }
        }
    }

    private static SemanticContentItem item() {
        return new SemanticContentItem(
                ROW_EVALUATION_ID.toString(),
                CONTENT_HASH,
                "ru-RU",
                "PROMO",
                "provider-limits-profile-v1",
                "Заголовок",
                "Описание",
                List.of()
        );
    }

    private static PushSemanticTaskOutput noFindings(
            SemanticTaskType taskType,
            SemanticContentItem item
    ) {
        return switch (taskType) {
            case CLAIM_EXTRACT -> new ClaimExtractOutput(
                    "claim-extract-v1",
                    List.of(new ClaimItemResult(
                            item.itemRef(),
                            item.contentHash(),
                            ItemResultStatus.NO_FINDINGS,
                            List.of(),
                            null
                    ))
            );
            case LANGUAGE_RELATION_EVALUATE ->
                    new LanguageRelationOutput(
                            "language-relation-v1",
                            List.of(new LanguageItemResult(
                                    item.itemRef(),
                                    item.contentHash(),
                                    ItemResultStatus.NO_FINDINGS,
                                    List.of(),
                                    null
                            ))
                    );
            case TONE_SAFETY_CLASSIFY -> new ToneSafetyOutput(
                    "tone-safety-v1",
                    List.of(new ToneItemResult(
                            item.itemRef(),
                            item.contentHash(),
                            ItemResultStatus.NO_FINDINGS,
                            List.of(),
                            null
                    ))
            );
            default -> throw new IllegalArgumentException(
                    "initial task required"
            );
        };
    }

    private static PushSemanticBatchAccess access(
            SemanticTaskType taskType,
            ContentTaskInput input,
            PushSemanticBatchVersions versions,
            int ordinal
    ) {
        return new PushSemanticBatchAccess(
                PROJECT_ID,
                RUN_ID,
                PushSemanticBatchAccess.EvaluationSubjectType
                        .ROW_REVISION,
                ROW_EVALUATION_ID,
                id(ordinal),
                id(100 + ordinal),
                taskType,
                CONFIG_FINGERPRINT,
                PushSemanticTaskInputFingerprint.digest(input),
                versions,
                DEADLINE,
                List.of(new PushSemanticBatchAccess.ExpectedReference(
                        ROW_EVALUATION_ID.toString(),
                        CONTENT_HASH,
                        null
                ))
        );
    }

    private static Map<SemanticTaskType, PushSemanticBatchVersions>
    versions() {
        PushSemanticTaskContractRegistry contracts =
                new PushSemanticTaskContractRegistry(
                        new PushSemanticRubricRegistry(),
                        new PushSemanticOutputSchemaRegistry()
                );
        EnumMap<SemanticTaskType, PushSemanticBatchVersions> values =
                new EnumMap<>(SemanticTaskType.class);
        for (SemanticTaskType taskType : SemanticTaskType.values()) {
            var contract = contracts.require(taskType);
            values.put(taskType, new PushSemanticBatchVersions(
                    "push-content-v1",
                    contract.rubric().promptVersion(),
                    contract.rubric().rubricDigest(),
                    contract.rubric().rubricVersion(),
                    contract.rubric().rubricDigest(),
                    contract.outputSchema().outputContractVersion(),
                    contract.outputSchema().schemaDigest(),
                    PushSemanticOllamaCapabilityProbe.PROFILE_VERSION,
                    MODEL_FINGERPRINT,
                    PushRowSemanticRuntimeService
                            .CALIBRATION_PROFILE_VERSION,
                    "push-remediation-v1",
                    PushSemanticBatchSanitizer.VERSION,
                    PushRowSemanticRuntimeService
                            .REFERENCE_SNAPSHOT_VERSION
            ));
        }
        return Map.copyOf(values);
    }

    private static UUID id(int ordinal) {
        return new UUID(0L, ordinal);
    }
}
