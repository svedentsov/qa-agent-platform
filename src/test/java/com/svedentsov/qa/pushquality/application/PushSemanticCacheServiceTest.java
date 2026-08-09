package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushSemanticCacheService
        .AdmissionStatus;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationReason;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushSemanticCacheContracts
        .FingerprintComponent;
import com.svedentsov.qa.pushquality.domain.PushSemanticCacheContracts
        .FullEvaluationFingerprint;
import com.svedentsov.qa.pushquality.domain.PushSemanticCacheContracts
        .SemanticTerminalOutcome;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .AbstainReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimExtractOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimType;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .FindingVerifyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageRelationOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RationaleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationPlanOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationSelection;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneSafetyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .VerificationDecision;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .VerificationReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.pushquality.infrastructure
        .BoundedInMemoryPushSemanticCache;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticCacheServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "00000000-0000-0000-0000-000000000201"
    );
    private static final UUID EXECUTION_REF = UUID.fromString(
            "00000000-0000-0000-0000-000000000202"
    );
    private static final UUID ATTEMPT_REF = UUID.fromString(
            "00000000-0000-0000-0000-000000000203"
    );
    private static final String CONTENT_HASH = "1".repeat(64);
    private static final Instant NOW = Instant.parse(
            "2026-07-28T12:00:00Z"
    );
    private static final Instant RETENTION_DEADLINE =
            NOW.plusSeconds(3_600);

    private Clock clock;
    private BoundedInMemoryPushSemanticCache cache;
    private PushSemanticCacheService service;

    @BeforeEach
    void setUp() {
        clock = Clock.fixed(NOW, ZoneOffset.UTC);
        cache = new BoundedInMemoryPushSemanticCache(
                8,
                4,
                Duration.ofMinutes(15),
                clock
        );
        service = new PushSemanticCacheService(cache, clock);
    }

    @AfterEach
    void tearDown() {
        cache.close();
    }

    @Test
    void reusesOnlyAnExactFullyValidatedTerminalOutput() {
        FullEvaluationFingerprint fingerprint = fingerprint(
                PROJECT_ID,
                CONTENT_HASH,
                SemanticTaskType.CLAIM_EXTRACT,
                "claim-extract-v1",
                components("claim-extract-v1")
        );
        ClaimExtractOutput output = noFindingsOutput(CONTENT_HASH);

        assertThat(service.lookup(
                SemanticCachePolicy.ALLOW_REUSE,
                fingerprint
        ).status()).isEqualTo(CacheStatus.MISS);
        var admission = service.admit(
                SemanticCachePolicy.ALLOW_REUSE,
                fingerprint,
                output,
                receipt(
                        fingerprint,
                        output,
                        SemanticTerminalOutcome.NO_FINDINGS,
                        Flags.all()
                ),
                RETENTION_DEADLINE
        );

        assertThat(admission.status()).isEqualTo(AdmissionStatus.STORED);
        assertThat(admission.cacheStatus()).isEqualTo(CacheStatus.MISS);
        var reused = service.lookup(
                SemanticCachePolicy.ALLOW_REUSE,
                fingerprint
        );
        assertThat(reused.status()).isEqualTo(CacheStatus.REUSED);
        assertThat(reused.entry().output()).isEqualTo(output);
        assertThat(reused.entry().sourceExecutionRef())
                .isEqualTo(EXECUTION_REF);
    }

    @Test
    void differentProjectContentOrRuntimeDimensionAlwaysMisses() {
        EnumMap<FingerprintComponent, String> manifest =
                components("claim-extract-v1");
        FullEvaluationFingerprint baseline = fingerprint(
                PROJECT_ID,
                CONTENT_HASH,
                SemanticTaskType.CLAIM_EXTRACT,
                "claim-extract-v1",
                manifest
        );
        ClaimExtractOutput output = noFindingsOutput(CONTENT_HASH);
        service.admit(
                SemanticCachePolicy.ALLOW_REUSE,
                baseline,
                output,
                receipt(
                        baseline,
                        output,
                        SemanticTerminalOutcome.NO_FINDINGS,
                        Flags.all()
                ),
                RETENTION_DEADLINE
        );

        EnumMap<FingerprintComponent, String> changedRuntime =
                new EnumMap<>(manifest);
        changedRuntime.put(
                FingerprintComponent.RUNTIME_CONTAINER_IMAGE_DIGEST,
                "b".repeat(64)
        );
        assertMiss(fingerprint(
                UUID.fromString(
                        "00000000-0000-0000-0000-000000000204"
                ),
                CONTENT_HASH,
                SemanticTaskType.CLAIM_EXTRACT,
                "claim-extract-v1",
                manifest
        ));
        assertMiss(fingerprint(
                PROJECT_ID,
                "2".repeat(64),
                SemanticTaskType.CLAIM_EXTRACT,
                "claim-extract-v1",
                manifest
        ));
        assertMiss(fingerprint(
                PROJECT_ID,
                CONTENT_HASH,
                SemanticTaskType.CLAIM_EXTRACT,
                "claim-extract-v1",
                changedRuntime
        ));
    }

    @Test
    void bypassNeverReadsAndCannotOverwriteAnImmutableEntry() {
        CountingCachePort counting = new CountingCachePort(cache);
        PushSemanticCacheService countedService =
                new PushSemanticCacheService(counting, clock);
        FullEvaluationFingerprint fingerprint = claimFingerprint();
        ClaimExtractOutput initialOutput = noFindingsOutput(CONTENT_HASH);
        ClaimExtractOutput conflictingOutput = completedOutput(
                CONTENT_HASH,
                "sensitive evidence"
        );

        assertThat(countedService.lookup(
                SemanticCachePolicy.BYPASS,
                fingerprint
        ).status()).isEqualTo(CacheStatus.BYPASSED);
        assertThat(counting.reads).isZero();

        var initial = countedService.admit(
                SemanticCachePolicy.BYPASS,
                fingerprint,
                initialOutput,
                receipt(
                        fingerprint,
                        initialOutput,
                        SemanticTerminalOutcome.NO_FINDINGS,
                        Flags.all()
                ),
                RETENTION_DEADLINE
        );
        var conflict = countedService.admit(
                SemanticCachePolicy.BYPASS,
                fingerprint,
                conflictingOutput,
                receipt(
                        fingerprint,
                        conflictingOutput,
                        SemanticTerminalOutcome.COMPLETED,
                        Flags.all()
                ),
                RETENTION_DEADLINE
        );

        assertThat(initial.status()).isEqualTo(AdmissionStatus.STORED);
        assertThat(initial.cacheStatus()).isEqualTo(CacheStatus.BYPASSED);
        assertThat(conflict.status())
                .isEqualTo(AdmissionStatus.REJECTED_CONFLICT);
        assertThat(counting.reads).isZero();
        assertThat(counting.writes).isEqualTo(2);
        assertThat(countedService.lookup(
                SemanticCachePolicy.ALLOW_REUSE,
                fingerprint
        ).entry().output()).isEqualTo(initialOutput);
    }

    @Test
    void sameKeyAndPayloadAreIdempotentWithoutChangingProvenance() {
        FullEvaluationFingerprint fingerprint = claimFingerprint();
        ClaimExtractOutput output = noFindingsOutput(CONTENT_HASH);
        PushSemanticValidationReceipt firstReceipt = receipt(
                fingerprint,
                output,
                SemanticTerminalOutcome.NO_FINDINGS,
                Flags.all()
        );
        assertThat(service.admit(
                SemanticCachePolicy.ALLOW_REUSE,
                fingerprint,
                output,
                firstReceipt,
                RETENTION_DEADLINE
        ).status()).isEqualTo(AdmissionStatus.STORED);

        PushSemanticValidationReceipt secondReceipt = receipt(
                fingerprint,
                output,
                SemanticTerminalOutcome.NO_FINDINGS,
                Flags.all(),
                UUID.fromString(
                        "00000000-0000-0000-0000-000000000205"
                ),
                UUID.fromString(
                        "00000000-0000-0000-0000-000000000206"
                )
        );
        assertThat(service.admit(
                SemanticCachePolicy.ALLOW_REUSE,
                fingerprint,
                output,
                secondReceipt,
                RETENTION_DEADLINE
        ).status()).isEqualTo(AdmissionStatus.ALREADY_PRESENT);
        assertThat(service.lookup(
                SemanticCachePolicy.ALLOW_REUSE,
                fingerprint
        ).entry().sourceExecutionRef()).isEqualTo(EXECUTION_REF);
    }

    @Test
    void rejectsEveryUnsafeOutcomeAndEveryMissingValidationProof() {
        FullEvaluationFingerprint fingerprint = claimFingerprint();
        ClaimExtractOutput output = noFindingsOutput(CONTENT_HASH);
        List<SemanticTerminalOutcome> unsafe = List.of(
                SemanticTerminalOutcome.ABSTAIN,
                SemanticTerminalOutcome.INVALID_OUTPUT,
                SemanticTerminalOutcome.RETRYABLE_FAILURE,
                SemanticTerminalOutcome.PARTIAL,
                SemanticTerminalOutcome.INCOMPLETE,
                SemanticTerminalOutcome.BUDGET_EXHAUSTED,
                SemanticTerminalOutcome.UNAVAILABLE,
                SemanticTerminalOutcome.REJECTED_BY_VALIDATOR,
                SemanticTerminalOutcome.FAILED
        );
        unsafe.forEach(outcome -> assertRejected(
                fingerprint,
                output,
                receipt(
                        fingerprint,
                        output,
                        outcome,
                        Flags.all()
                )
        ));

        for (int index = 0; index < Flags.COUNT; index++) {
            assertRejected(
                    fingerprint,
                    output,
                    receipt(
                            fingerprint,
                            output,
                            SemanticTerminalOutcome.NO_FINDINGS,
                            Flags.all().without(index)
                    )
            );
        }
        assertThat(cache.size(PROJECT_ID)).isZero();
    }

    @Test
    void bindsReceiptOutputAndExactSingleContentAgainstReplay() {
        FullEvaluationFingerprint fingerprint = claimFingerprint();
        ClaimExtractOutput valid = noFindingsOutput(CONTENT_HASH);
        ClaimExtractOutput wrongContent = noFindingsOutput(
                "2".repeat(64)
        );
        ClaimExtractOutput changedOutput = completedOutput(
                CONTENT_HASH,
                "sale"
        );
        FullEvaluationFingerprint otherInput = withTaskInput(
                fingerprint,
                "3".repeat(64)
        );

        assertRejected(
                fingerprint,
                wrongContent,
                receipt(
                        fingerprint,
                        wrongContent,
                        SemanticTerminalOutcome.NO_FINDINGS,
                        Flags.all()
                )
        );
        assertRejected(
                fingerprint,
                changedOutput,
                receipt(
                        fingerprint,
                        valid,
                        SemanticTerminalOutcome.NO_FINDINGS,
                        Flags.all()
                )
        );
        assertRejected(
                otherInput,
                valid,
                receipt(
                        fingerprint,
                        valid,
                        SemanticTerminalOutcome.NO_FINDINGS,
                        Flags.all()
                )
        );

        ClaimExtractOutput multiItem = new ClaimExtractOutput(
                "claim-extract-v1",
                List.of(
                        noFinding("item-1", CONTENT_HASH),
                        noFinding("item-2", "2".repeat(64))
                )
        );
        assertRejected(
                fingerprint,
                multiItem,
                receipt(
                        fingerprint,
                        multiItem,
                        SemanticTerminalOutcome.NO_FINDINGS,
                        Flags.all()
                )
        );
    }

    @Test
    void rejectsMissingMismatchedAndAbstainedCoverage() {
        FullEvaluationFingerprint fingerprint = claimFingerprint();
        ClaimExtractOutput output = noFindingsOutput(CONTENT_HASH);
        PushSemanticValidationReceipt mismatched =
                receiptWithReferences(
                        fingerprint,
                        output,
                        SemanticTerminalOutcome.NO_FINDINGS,
                        List.of("item-1"),
                        List.of("item-2")
                );
        PushSemanticValidationReceipt empty = receiptWithReferences(
                fingerprint,
                output,
                SemanticTerminalOutcome.NO_FINDINGS,
                List.of(),
                List.of()
        );
        PushSemanticValidationReceipt wrongOutputReference =
                receiptWithReferences(
                        fingerprint,
                        output,
                        SemanticTerminalOutcome.NO_FINDINGS,
                        List.of("item-2"),
                        List.of("item-2")
                );
        ClaimExtractOutput abstain = new ClaimExtractOutput(
                "claim-extract-v1",
                List.of(new ClaimItemResult(
                        "item-1",
                        CONTENT_HASH,
                        ItemResultStatus.ABSTAIN,
                        List.of(),
                        AbstainReason.AMBIGUOUS_INPUT
                ))
        );

        assertRejected(fingerprint, output, mismatched);
        assertRejected(fingerprint, output, empty);
        assertRejected(fingerprint, output, wrongOutputReference);
        assertRejected(
                fingerprint,
                abstain,
                receipt(
                        fingerprint,
                        abstain,
                        SemanticTerminalOutcome.COMPLETED,
                        Flags.all()
                )
        );
        assertThat(service.admit(
                SemanticCachePolicy.BYPASS,
                fingerprint,
                output,
                receipt(
                        fingerprint,
                        output,
                        SemanticTerminalOutcome.NO_FINDINGS,
                        Flags.all().without(6)
                ),
                RETENTION_DEADLINE
        ).status()).isEqualTo(AdmissionStatus.REJECTED_UNSAFE);
    }

    @Test
    void supportsAllFiveStrictTaskShapesWithPerItemAdmission() {
        assertStored(
                claimFingerprint(),
                noFindingsOutput(CONTENT_HASH),
                SemanticTerminalOutcome.NO_FINDINGS
        );

        FullEvaluationFingerprint languageFingerprint = fingerprint(
                PROJECT_ID,
                CONTENT_HASH,
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                "language-relation-v1",
                components("language-relation-v1")
        );
        assertStored(
                languageFingerprint,
                new LanguageRelationOutput(
                        "language-relation-v1",
                        List.of(new LanguageItemResult(
                                "item-1",
                                CONTENT_HASH,
                                ItemResultStatus.NO_FINDINGS,
                                List.of(),
                                null
                        ))
                ),
                SemanticTerminalOutcome.NO_FINDINGS
        );

        FullEvaluationFingerprint toneFingerprint = fingerprint(
                PROJECT_ID,
                CONTENT_HASH,
                SemanticTaskType.TONE_SAFETY_CLASSIFY,
                "tone-safety-v1",
                components("tone-safety-v1")
        );
        assertStored(
                toneFingerprint,
                new ToneSafetyOutput(
                        "tone-safety-v1",
                        List.of(new ToneItemResult(
                                "item-1",
                                CONTENT_HASH,
                                ItemResultStatus.NO_FINDINGS,
                                List.of(),
                                null
                        ))
                ),
                SemanticTerminalOutcome.NO_FINDINGS
        );

        FullEvaluationFingerprint verifierFingerprint = fingerprint(
                PROJECT_ID,
                CONTENT_HASH,
                SemanticTaskType.FINDING_VERIFY,
                "finding-verify-v1",
                components("finding-verify-v1")
        );
        assertStored(
                verifierFingerprint,
                new FindingVerifyOutput(
                        "finding-verify-v1",
                        "candidate-1",
                        ItemResultStatus.COMPLETED,
                        VerificationDecision.ACCEPT,
                        VerificationReason.EVIDENCE_SUPPORTS_RULE
                ),
                SemanticTerminalOutcome.COMPLETED
        );

        FullEvaluationFingerprint remediationFingerprint = fingerprint(
                PROJECT_ID,
                CONTENT_HASH,
                SemanticTaskType.REMEDIATION_PLAN,
                "remediation-plan-v1",
                components("remediation-plan-v1")
        );
        assertStored(
                remediationFingerprint,
                new RemediationPlanOutput(
                        "remediation-plan-v1",
                        List.of(new RemediationItemResult(
                                "candidate-1",
                                ItemResultStatus.COMPLETED,
                                new RemediationSelection(
                                        RemediationStatus.NOT_APPLICABLE,
                                        RemediationReason.NO_ACTION_REQUIRED,
                                        null,
                                        List.of(),
                                        List.of()
                                ),
                                null
                        ))
                ),
                SemanticTerminalOutcome.COMPLETED
        );
    }

    @Test
    void authoritativeRetentionRejectsExpiredSource() {
        FullEvaluationFingerprint fingerprint = claimFingerprint();
        ClaimExtractOutput output = noFindingsOutput(CONTENT_HASH);

        assertThat(service.admit(
                SemanticCachePolicy.ALLOW_REUSE,
                fingerprint,
                output,
                receipt(
                        fingerprint,
                        output,
                        SemanticTerminalOutcome.NO_FINDINGS,
                        Flags.all()
                ),
                NOW.minusSeconds(1)
        ).status()).isEqualTo(AdmissionStatus.REJECTED_UNSAFE);
        assertThat(cache.size(PROJECT_ID)).isZero();
    }

    @Test
    void authoritativeDeadlineOwnsExpiry() {
        Instant authoritativeDeadline = NOW.plusSeconds(7_200);
        PushSemanticCacheService capturingService =
                new PushSemanticCacheService(cache, clock);
        FullEvaluationFingerprint fingerprint = claimFingerprint();
        ClaimExtractOutput output = noFindingsOutput(CONTENT_HASH);

        assertThat(capturingService.admit(
                SemanticCachePolicy.ALLOW_REUSE,
                fingerprint,
                output,
                receipt(
                        fingerprint,
                        output,
                        SemanticTerminalOutcome.NO_FINDINGS,
                        Flags.all()
                ),
                authoritativeDeadline
        ).status()).isEqualTo(AdmissionStatus.STORED);
        assertThat(capturingService.lookup(
                SemanticCachePolicy.ALLOW_REUSE,
                fingerprint
        ).entry().expiresAt()).isEqualTo(authoritativeDeadline);
    }

    @Test
    void storageEntryRejectsCorruptPayloadBeforeItCanPoisonAKey() {
        FullEvaluationFingerprint fingerprint = claimFingerprint();
        ClaimExtractOutput output = noFindingsOutput(CONTENT_HASH);
        PushSemanticValidationReceipt corruptReceipt =
                new PushSemanticValidationReceipt(
                        fingerprint.digest(),
                        fingerprint.components().get(
                                FingerprintComponent.TASK_INPUT_FINGERPRINT
                        ),
                        "f".repeat(64),
                        EXECUTION_REF,
                        ATTEMPT_REF,
                        SemanticTerminalOutcome.NO_FINDINGS,
                        List.of("item-1"),
                        List.of("item-1"),
                        true,
                        true,
                        true,
                        true,
                        true,
                        true,
                        true,
                        true,
                        true
                );
        assertThatThrownBy(() -> new PushSemanticCacheEntry(
                        fingerprint,
                        output,
                        corruptReceipt,
                        NOW,
                        NOW.plusSeconds(3_600)
                ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unsafe semantic output");
        assertStored(
                fingerprint,
                output,
                SemanticTerminalOutcome.NO_FINDINGS
        );
        assertThat(service.lookup(
                SemanticCachePolicy.ALLOW_REUSE,
                fingerprint
        ).status()).isEqualTo(CacheStatus.REUSED);
    }

    @Test
    void hostileCrossProjectStoreEntryFailsClosedAndIsNotExposed() {
        FullEvaluationFingerprint requested = claimFingerprint();
        FullEvaluationFingerprint foreign = fingerprint(
                UUID.fromString(
                        "00000000-0000-0000-0000-000000000207"
                ),
                CONTENT_HASH,
                SemanticTaskType.CLAIM_EXTRACT,
                "claim-extract-v1",
                components("claim-extract-v1")
        );
        ClaimExtractOutput output = noFindingsOutput(CONTENT_HASH);
        PushSemanticCacheEntry foreignEntry = new PushSemanticCacheEntry(
                foreign,
                output,
                receipt(
                        foreign,
                        output,
                        SemanticTerminalOutcome.NO_FINDINGS,
                        Flags.all()
                ),
                NOW,
                NOW.plusSeconds(3_600)
        );
        HostileCachePort hostile = new HostileCachePort(foreignEntry);

        assertThat(new PushSemanticCacheService(
                hostile,
                clock
        ).lookup(
                SemanticCachePolicy.ALLOW_REUSE,
                requested
        ).status()).isEqualTo(CacheStatus.MISS);
        assertThat(hostile.evictedProject).isEqualTo(PROJECT_ID);
        assertThat(hostile.evictedFingerprint)
                .isEqualTo(requested.digest());
        assertThat(hostile.evictedEntry).isSameAs(foreignEntry);
    }

    @Test
    void jacksonAndStringRenderingCannotExposePrivateEvidence() throws Exception {
        String excerpt = "private-evidence-sentinel";
        FullEvaluationFingerprint fingerprint = claimFingerprint();
        ClaimExtractOutput output = completedOutput(CONTENT_HASH, excerpt);
        service.admit(
                SemanticCachePolicy.ALLOW_REUSE,
                fingerprint,
                output,
                receipt(
                        fingerprint,
                        output,
                        SemanticTerminalOutcome.COMPLETED,
                        Flags.all()
                ),
                RETENTION_DEADLINE
        );

        var lookup = service.lookup(
                SemanticCachePolicy.ALLOW_REUSE,
                fingerprint
        );
        String json = new ObjectMapper().writeValueAsString(lookup);
        assertThat(json)
                .doesNotContain(excerpt)
                .doesNotContain("outputFingerprint")
                .isEqualTo("{\"status\":\"REUSED\"}");
        assertThat(lookup.toString()).doesNotContain(excerpt);
        assertThat(lookup.entry().toString())
                .doesNotContain(excerpt)
                .contains("[PRIVATE_SEMANTIC_PAYLOAD]");
    }

    @Test
    void outputFingerprintChangesWithEverySecurityRelevantClaimField() {
        ClaimExtractOutput baseline = completedOutput(CONTENT_HASH, "sale");
        ClaimExtractOutput changedExcerpt = completedOutput(
                CONTENT_HASH,
                "deal"
        );
        ClaimExtractOutput changedContent = completedOutput(
                "2".repeat(64),
                "sale"
        );
        ClaimExtractOutput changedReference = new ClaimExtractOutput(
                "claim-extract-v1",
                List.of(completedItem("item-2", CONTENT_HASH, "sale"))
        );
        ClaimExtractOutput changedStatus = noFindingsOutput(CONTENT_HASH);

        assertThat(List.of(
                changedExcerpt,
                changedContent,
                changedReference,
                changedStatus
        )).allSatisfy(changed -> assertThat(
                PushSemanticOutputFingerprint.digest(changed)
        ).isNotEqualTo(PushSemanticOutputFingerprint.digest(baseline)));
        assertThat(PushSemanticOutputFingerprint.digest(
                noFindingsOutput(CONTENT_HASH)
        )).isEqualTo(
                "97c50aa1cf1bcb73968f1bec0ace7452"
                        + "743bfbab6a5c0bba55efa218438ca5ca"
        );
    }

    private void assertMiss(FullEvaluationFingerprint fingerprint) {
        assertThat(service.lookup(
                SemanticCachePolicy.ALLOW_REUSE,
                fingerprint
        ).status()).isEqualTo(CacheStatus.MISS);
    }

    private void assertRejected(
            FullEvaluationFingerprint fingerprint,
            PushSemanticTaskOutput output,
            PushSemanticValidationReceipt receipt
    ) {
        assertThat(service.admit(
                SemanticCachePolicy.ALLOW_REUSE,
                fingerprint,
                output,
                receipt,
                RETENTION_DEADLINE
        ).status()).isEqualTo(AdmissionStatus.REJECTED_UNSAFE);
    }

    private void assertStored(
            FullEvaluationFingerprint fingerprint,
            PushSemanticTaskOutput output,
            SemanticTerminalOutcome outcome
    ) {
        assertThat(service.admit(
                SemanticCachePolicy.ALLOW_REUSE,
                fingerprint,
                output,
                receipt(fingerprint, output, outcome, Flags.all()),
                RETENTION_DEADLINE
        ).status()).isEqualTo(AdmissionStatus.STORED);
    }

    private PushSemanticValidationReceipt receipt(
            FullEvaluationFingerprint fingerprint,
            PushSemanticTaskOutput output,
            SemanticTerminalOutcome outcome,
            Flags flags
    ) {
        return receipt(
                fingerprint,
                output,
                outcome,
                flags,
                EXECUTION_REF,
                ATTEMPT_REF
        );
    }

    private PushSemanticValidationReceipt receiptWithReferences(
            FullEvaluationFingerprint fingerprint,
            PushSemanticTaskOutput output,
            SemanticTerminalOutcome outcome,
            List<String> expectedReferences,
            List<String> validatedReferences
    ) {
        return new PushSemanticValidationReceipt(
                fingerprint.digest(),
                fingerprint.components().get(
                        FingerprintComponent.TASK_INPUT_FINGERPRINT
                ),
                PushSemanticOutputFingerprint.digest(output),
                EXECUTION_REF,
                ATTEMPT_REF,
                outcome,
                expectedReferences,
                validatedReferences,
                true,
                true,
                true,
                true,
                true,
                true,
                true,
                true,
                true
        );
    }

    private PushSemanticValidationReceipt receipt(
            FullEvaluationFingerprint fingerprint,
            PushSemanticTaskOutput output,
            SemanticTerminalOutcome outcome,
            Flags flags,
            UUID executionRef,
            UUID attemptRef
    ) {
        String reference = reference(output);
        return new PushSemanticValidationReceipt(
                fingerprint.digest(),
                fingerprint.components().get(
                        FingerprintComponent.TASK_INPUT_FINGERPRINT
                ),
                PushSemanticOutputFingerprint.digest(output),
                executionRef,
                attemptRef,
                outcome,
                List.of(reference),
                List.of(reference),
                flags.schema(),
                flags.reference(),
                flags.taxonomy(),
                flags.evidence(),
                flags.sanitization(),
                flags.applicability(),
                flags.security(),
                flags.reducer(),
                flags.budget()
        );
    }

    private String reference(PushSemanticTaskOutput output) {
        return switch (output) {
            case ClaimExtractOutput value ->
                    value.results().getFirst().itemRef();
            case LanguageRelationOutput value ->
                    value.results().getFirst().itemRef();
            case ToneSafetyOutput value ->
                    value.results().getFirst().itemRef();
            case ConfigurableEvaluatorOutput ignored -> throw new IllegalArgumentException(
                    "Tone of Voice cache admission is intentionally disabled"
            );
            case FindingVerifyOutput value -> value.candidateRef();
            case RemediationPlanOutput value ->
                    value.results().getFirst().candidateRef();
        };
    }

    private FullEvaluationFingerprint claimFingerprint() {
        return fingerprint(
                PROJECT_ID,
                CONTENT_HASH,
                SemanticTaskType.CLAIM_EXTRACT,
                "claim-extract-v1",
                components("claim-extract-v1")
        );
    }

    private FullEvaluationFingerprint withTaskInput(
            FullEvaluationFingerprint source,
            String taskInput
    ) {
        EnumMap<FingerprintComponent, String> changed =
                new EnumMap<>(source.components());
        changed.put(
                FingerprintComponent.TASK_INPUT_FINGERPRINT,
                taskInput
        );
        return fingerprint(
                source.projectId(),
                source.contentHash(),
                source.taskType(),
                source.outputSchemaVersion(),
                changed
        );
    }

    private FullEvaluationFingerprint fingerprint(
            UUID projectId,
            String contentHash,
            SemanticTaskType taskType,
            String outputSchemaVersion,
            EnumMap<FingerprintComponent, String> manifest
    ) {
        manifest.put(
                FingerprintComponent.OUTPUT_SCHEMA_VERSION,
                outputSchemaVersion
        );
        return new FullEvaluationFingerprint(
                projectId,
                contentHash,
                taskType,
                manifest
        );
    }

    private EnumMap<FingerprintComponent, String> components(
            String outputSchemaVersion
    ) {
        EnumMap<FingerprintComponent, String> result =
                new EnumMap<>(FingerprintComponent.class);
        for (FingerprintComponent component : FingerprintComponent.values()) {
            String value = switch (component.valueKind()) {
                case LOCALE -> "ru-RU";
                case CODE -> "PINNED";
                case VERSION -> "pinned-v1";
                case SHA256 -> "a".repeat(64);
                case UNSIGNED_INTEGER -> "1";
                case SIGNED_INTEGER -> "424242";
                case DECIMAL -> "1";
                case BOOLEAN -> "false";
            };
            result.put(component, value);
        }
        result.put(
                FingerprintComponent.OUTPUT_SCHEMA_VERSION,
                outputSchemaVersion
        );
        return result;
    }

    private ClaimExtractOutput noFindingsOutput(String contentHash) {
        return new ClaimExtractOutput(
                "claim-extract-v1",
                List.of(noFinding("item-1", contentHash))
        );
    }

    private ClaimItemResult noFinding(
            String reference,
            String contentHash
    ) {
        return new ClaimItemResult(
                reference,
                contentHash,
                ItemResultStatus.NO_FINDINGS,
                List.of(),
                null
        );
    }

    private ClaimExtractOutput completedOutput(
            String contentHash,
            String excerpt
    ) {
        return new ClaimExtractOutput(
                "claim-extract-v1",
                List.of(completedItem("item-1", contentHash, excerpt))
        );
    }

    private ClaimItemResult completedItem(
            String reference,
            String contentHash,
            String excerpt
    ) {
        int length = excerpt.codePointCount(0, excerpt.length());
        return new ClaimItemResult(
                reference,
                contentHash,
                ItemResultStatus.COMPLETED,
                List.of(new ClaimCandidate(
                        ClaimType.DISCOUNT,
                        new EvidenceSpan(
                                SemanticContentField.TITLE,
                                0,
                                length,
                                excerpt
                        ),
                        excerpt,
                        RationaleCode.EXPLICIT_LITERAL
                )),
                null
        );
    }

    private record Flags(
            boolean schema,
            boolean reference,
            boolean taxonomy,
            boolean evidence,
            boolean sanitization,
            boolean applicability,
            boolean security,
            boolean reducer,
            boolean budget
    ) {

        private static final int COUNT = 9;

        private static Flags all() {
            return new Flags(
                    true,
                    true,
                    true,
                    true,
                    true,
                    true,
                    true,
                    true,
                    true
            );
        }

        private Flags without(int index) {
            boolean[] values = {
                    schema,
                    reference,
                    taxonomy,
                    evidence,
                    sanitization,
                    applicability,
                    security,
                    reducer,
                    budget
            };
            values[index] = false;
            return new Flags(
                    values[0],
                    values[1],
                    values[2],
                    values[3],
                    values[4],
                    values[5],
                    values[6],
                    values[7],
                    values[8]
            );
        }
    }

    private static final class CountingCachePort
            implements PushSemanticCachePort {

        private final PushSemanticCachePort delegate;
        private int reads;
        private int writes;

        private CountingCachePort(PushSemanticCachePort delegate) {
            this.delegate = delegate;
        }

        @Override
        public Optional<PushSemanticCacheEntry> find(
                UUID projectId,
                String evaluationFingerprint
        ) {
            reads++;
            return delegate.find(projectId, evaluationFingerprint);
        }

        @Override
        public CacheWriteResult putIfAbsent(
                PushSemanticCacheEntry entry
        ) {
            writes++;
            return delegate.putIfAbsent(entry);
        }

        @Override
        public boolean evictIfSame(
                UUID projectId,
                String evaluationFingerprint,
                PushSemanticCacheEntry expectedEntry
        ) {
            return delegate.evictIfSame(
                    projectId,
                    evaluationFingerprint,
                    expectedEntry
            );
        }
    }

    private static final class HostileCachePort
            implements PushSemanticCachePort {

        private final PushSemanticCacheEntry returnedEntry;
        private UUID evictedProject;
        private String evictedFingerprint;
        private PushSemanticCacheEntry evictedEntry;

        private HostileCachePort(PushSemanticCacheEntry returnedEntry) {
            this.returnedEntry = returnedEntry;
        }

        @Override
        public Optional<PushSemanticCacheEntry> find(
                UUID projectId,
                String evaluationFingerprint
        ) {
            return Optional.of(returnedEntry);
        }

        @Override
        public CacheWriteResult putIfAbsent(
                PushSemanticCacheEntry entry
        ) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean evictIfSame(
                UUID projectId,
                String evaluationFingerprint,
                PushSemanticCacheEntry expectedEntry
        ) {
            evictedProject = projectId;
            evictedFingerprint = evaluationFingerprint;
            evictedEntry = expectedEntry;
            return false;
        }
    }
}
