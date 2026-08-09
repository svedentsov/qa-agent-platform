package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ContentField;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ProviderLimitProfile;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Preflight;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PreflightStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.ContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowEvaluationStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SemanticState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.DetailContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.DetailReviewState;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.EvaluationTrigger;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.FindingDetail;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.FindingResolution;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.RemediationDetail;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ReviewAction;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ReviewCommand;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ReviewResult;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.RevisionSummary;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.RowDetailSnapshot;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticStageDetail;
import com.svedentsov.qa.pushquality.infrastructure.PushQualityOperationalMetrics;
import com.svedentsov.qa.pushquality.infrastructure.PushQualitySafeTelemetry;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushRowDetailServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "66000000-0000-0000-0000-000000000001"
    );
    private static final UUID RUN_ID = UUID.fromString(
            "66000000-0000-0000-0000-000000000002"
    );
    private static final UUID ROW_ID = UUID.fromString(
            "66000000-0000-0000-0000-000000000003"
    );
    private static final UUID EVALUATION_ID = UUID.fromString(
            "66000000-0000-0000-0000-000000000004"
    );
    private static final UUID ARTIFACT_ID = UUID.fromString(
            "66000000-0000-0000-0000-000000000005"
    );
    private static final UUID CLUSTER_ID = UUID.fromString(
            "66000000-0000-0000-0000-000000000006"
    );
    private static final Instant NOW =
            Instant.parse("2026-07-28T11:30:00Z");

    private final ObjectMapper objectMapper = new ObjectMapper()
            .findAndRegisterModules();
    private PushProjectScopeAuthorizer authorizer;
    private PushRunRepositoryPort runs;
    private PushRowDetailPort details;
    private PushArtifactStorePort artifacts;
    private PushRowDetailService service;

    @BeforeEach
    void setUp() {
        authorizer = mock(PushProjectScopeAuthorizer.class);
        runs = mock(PushRunRepositoryPort.class);
        details = mock(PushRowDetailPort.class);
        artifacts = mock(PushArtifactStorePort.class);
        service = new PushRowDetailService(
                authorizer,
                runs,
                details,
                artifacts,
                objectMapper,
                Clock.fixed(NOW, ZoneOffset.UTC),
                PushQualityOperationalMetrics.noop(),
                PushQualitySafeTelemetry.noop()
        );
        when(runs.findById(RUN_ID)).thenReturn(Mono.just(run()));
        when(authorizer.requireProjectAccess(PROJECT_ID)).thenReturn(Mono.just(
                RequestIdentity.authenticated(
                        "reviewer",
                        "auth0|reviewer",
                        List.of("USER"),
                        List.of(),
                        List.of(PROJECT_ID.toString()),
                        List.of()
                )
        ));
    }

    @Test
    void latestReturnsCanonicalContentMetricsLineageAndBackendActions() {
        when(details.find(PROJECT_ID, RUN_ID, ROW_ID, null))
                .thenReturn(Mono.just(snapshot(List.of())));
        when(artifacts.readContentRevision(
                eq(PROJECT_ID),
                eq(RUN_ID),
                any()
        )).thenReturn(Mono.just(new NormalizedContent(
                "Доставка сегодня",
                "Закажите до 20:00"
        )));

        var detail = service.latest(RUN_ID, ROW_ID).block();

        assertThat(detail).isNotNull();
        assertThat(detail.rowEvaluationId()).isEqualTo(EVALUATION_ID);
        assertThat(detail.contentVisibility())
                .isEqualTo(DetailContentVisibility.FULL);
        assertThat(detail.content().title()).isEqualTo("Доставка сегодня");
        assertThat(detail.maskedUserId()).isEqualTo("u-***-aaaa");
        assertThat(detail.displayMetrics())
                .containsKeys(
                        "titleGraphemes",
                        "descriptionGraphemes",
                        "appliedLimits"
                )
                .containsEntry("recipientGroupFingerprint", null)
                .containsEntry("exactContentGroupFingerprint", null);
        assertThat(objectMapper.valueToTree(detail.displayMetrics())
                .path("toneOfVoiceReduction")
                .path("ruleBreakdown").get(0)
                .path("evidence").path("excerpt").asText())
                .isEqualTo("user-123");
        assertThat(objectMapper.valueToTree(detail.displayMetrics()).at(
                "/customEvaluatorDiagnostics/modelResponse"
        ).asText()).isEqualTo("private model response");
        assertThat(detail.lineage().initialRowEvaluationId())
                .isEqualTo(EVALUATION_ID);
        assertThat(detail.corpus().duplicateType()).isEqualTo("SEMANTIC");
        assertThat(detail.corpus().clusterId())
                .isEqualTo(CLUSTER_ID.toString());
        assertThat(detail.corpus().clusterSize()).isEqualTo(3);
        assertThat(detail.corpus().semanticNearDuplicate()).isTrue();
        assertThat(detail.semanticStages())
                .singleElement()
                .satisfies(stage -> {
                    assertThat(stage.taskType())
                            .isEqualTo("TONE_SAFETY_CLASSIFY");
                    assertThat(stage.status()).isEqualTo("COMPLETED");
                    assertThat(stage.failureReasonCode()).isNull();
                });
        assertThat(detail.allowedActions())
                .anySatisfy(action -> {
                    assertThat(action.code()).isEqualTo("BLOCK_ROW");
                    assertThat(action.enabled()).isTrue();
                })
                .anySatisfy(action -> {
                    assertThat(action.code())
                            .isEqualTo("REEVALUATE_SAME_CONTENT");
                    assertThat(action.enabled()).isTrue();
                    assertThat(action.disabledReason()).isNull();
                });
        assertThat(detail.etag()).isEqualTo("\"push-row-4\"");
        assertThat(detail.toString())
                .doesNotContain("Доставка сегодня", "Закажите до 20:00");
    }

    @Test
    void completedEditedRevisionAllowsCorrectedRunAdmission() {
        when(details.find(PROJECT_ID, RUN_ID, ROW_ID, EVALUATION_ID))
                .thenReturn(Mono.just(snapshot(
                        List.of(),
                        SourceState.AVAILABLE,
                        ContentVisibility.AVAILABLE,
                        RUN_ID,
                        EVALUATION_ID,
                        EvaluationTrigger.EDITED_CONTENT,
                        RowEvaluationStatus.COMPLETED,
                        false,
                        null
                )));
        when(artifacts.readContentRevision(
                eq(PROJECT_ID),
                eq(RUN_ID),
                any()
        )).thenReturn(Mono.just(new NormalizedContent(
                "Corrected title",
                "Corrected description"
        )));

        var detail = service.revision(
                RUN_ID,
                ROW_ID,
                EVALUATION_ID
        ).block();

        assertThat(detail).isNotNull();
        assertThat(detail.allowedActions())
                .filteredOn(action -> action.code().equals(
                        "CREATE_CORRECTED_RUN"
                ))
                .singleElement()
                .satisfies(action -> {
                    assertThat(action.enabled()).isTrue();
                    assertThat(action.disabledReason()).isNull();
                });
    }

    @Test
    void sensitiveEvidenceDoesNotHideAuthorizedProductContent() {
        FindingDetail finding = sensitiveFinding();
        when(details.find(
                PROJECT_ID,
                RUN_ID,
                ROW_ID,
                EVALUATION_ID
        )).thenReturn(Mono.just(snapshot(List.of(finding))));
        when(artifacts.readContentRevision(
                eq(PROJECT_ID),
                eq(RUN_ID),
                any()
        )).thenReturn(Mono.just(new NormalizedContent(
                "user-123",
                "Безопасное описание"
        )));

        var detail = service.revision(
                RUN_ID,
                ROW_ID,
                EVALUATION_ID
        ).block();

        assertThat(detail).isNotNull();
        assertThat(detail.contentVisibility())
                .isEqualTo(DetailContentVisibility.FULL);
        assertThat(detail.content().title()).isEqualTo("user-123");
        assertThat(detail.content().description())
                .isEqualTo("Безопасное описание");
        var visibleEvidence = objectMapper.valueToTree(
                detail.displayMetrics()
        ).path("toneOfVoiceReduction")
                .path("ruleBreakdown").get(0)
                .path("evidence");
        assertThat(visibleEvidence.has("excerpt")).isTrue();
        assertThat(visibleEvidence.path("excerptRedacted").asBoolean())
                .isFalse();
        JsonNode maskedResponseBody = objectMapper.valueToTree(detail);
        assertThat(maskedResponseBody.toString())
                .contains("user-123")
                .doesNotContain(snapshot(List.of(finding)).userIdHmac());
        assertThat(maskedResponseBody.at(
                "/displayMetrics/toneOfVoiceReduction/"
                        + "ruleBreakdown/0/evidence/excerptRedacted"
        ).asBoolean()).isFalse();
        assertThat(detail.findings().getFirst().remediation().status())
                .isEqualTo("AVAILABLE");
        assertThat(detail.findings().getFirst().remediation().guidance())
                .contains("идентификатор получателя")
                .doesNotContain("user-123");
        assertThat(detail.improvementPlan().path("status").asText())
                .isEqualTo("AVAILABLE");
        assertThat(detail.improvementPlan()
                .path("generatedRewriteAvailable").asBoolean()).isFalse();
        assertThat(detail.allowedActions())
                .filteredOn(action -> action.code().equals("APPROVE_ROW"))
                .allSatisfy(action -> {
                    assertThat(action.enabled()).isFalse();
                    assertThat(action.disabledReason())
                            .isEqualTo("DETERMINISTIC_BLOCK_IMMUTABLE");
                });
    }

    @Test
    void readsCanonicalContentFromTheRunStoredInItsLocator() {
        UUID artifactRunId = UUID.fromString(
                "66000000-0000-0000-0000-000000000099"
        );
        when(details.find(PROJECT_ID, RUN_ID, ROW_ID, null))
                .thenReturn(Mono.just(snapshot(
                        List.of(),
                        SourceState.AVAILABLE,
                        ContentVisibility.AVAILABLE,
                        artifactRunId
                )));
        String locator = "pushquality://projects/" + PROJECT_ID
                + "/runs/" + artifactRunId
                + "/normalized/" + ARTIFACT_ID;
        when(artifacts.readContentRevision(
                PROJECT_ID,
                artifactRunId,
                locator
        )).thenReturn(Mono.just(new NormalizedContent(
                "Canonical title",
                "Canonical body"
        )));

        var detail = service.latest(RUN_ID, ROW_ID).block();

        assertThat(detail).isNotNull();
        assertThat(detail.content().title()).isEqualTo("Canonical title");
        verify(artifacts).readContentRevision(
                PROJECT_ID,
                artifactRunId,
                locator
        );
    }

    @Test
    void historicalRevisionDisablesEveryReviewAction() {
        UUID latestEvaluationId = UUID.fromString(
                "66000000-0000-0000-0000-000000000098"
        );
        when(details.find(
                PROJECT_ID,
                RUN_ID,
                ROW_ID,
                EVALUATION_ID
        )).thenReturn(Mono.just(snapshot(
                List.of(),
                SourceState.EXPIRED,
                ContentVisibility.EXPIRED,
                RUN_ID,
                latestEvaluationId
        )));

        var detail = service.revision(
                RUN_ID,
                ROW_ID,
                EVALUATION_ID
        ).block();

        assertThat(detail).isNotNull();
        assertThat(detail.lineage().latestRowEvaluationId())
                .isEqualTo(latestEvaluationId);
        assertThat(detail.allowedActions())
                .filteredOn(action -> List.of(
                        "ACCEPT_FINDING",
                        "DISMISS_FINDING",
                        "APPROVE_ROW",
                        "BLOCK_ROW"
                ).contains(action.code()))
                .hasSize(4)
                .allSatisfy(action -> {
                    assertThat(action.enabled()).isFalse();
                    assertThat(action.disabledReason())
                            .isEqualTo(
                                    "HISTORICAL_REVISION_IMMUTABLE"
                            );
                });
    }

    @Test
    void expiredSourceSuppressesGuidanceWithApprovedReason() {
        FindingDetail finding = sensitiveFinding();
        when(details.find(PROJECT_ID, RUN_ID, ROW_ID, null))
                .thenReturn(Mono.just(snapshot(
                        List.of(finding),
                        SourceState.EXPIRED,
                        ContentVisibility.EXPIRED
                )));

        var detail = service.latest(RUN_ID, ROW_ID).block();

        assertThat(detail).isNotNull();
        assertThat(detail.content()).isNull();
        var expiredEvidence = objectMapper.valueToTree(
                detail.displayMetrics()
        ).path("toneOfVoiceReduction")
                .path("ruleBreakdown").get(0)
                .path("evidence");
        assertThat(expiredEvidence.has("excerpt")).isFalse();
        assertThat(expiredEvidence.path("excerptRedacted").asBoolean())
                .isTrue();
        JsonNode genericDiagnostics = objectMapper.valueToTree(
                detail.displayMetrics()
        ).path("customEvaluatorDiagnostics");
        assertThat(genericDiagnostics.path("evaluatorCode").asText())
                .isEqualTo("CUSTOM_CLARITY");
        assertThat(genericDiagnostics.path("score").asInt()).isEqualTo(73);
        assertThat(genericDiagnostics.path("applicable").asBoolean()).isTrue();
        assertThat(genericDiagnostics.has("modelResponse")).isFalse();
        assertThat(genericDiagnostics.path(
                "modelResponseRedacted"
        ).asBoolean()).isTrue();
        assertThat(genericDiagnostics.at(
                "/evidence/excerptRedacted"
        ).asBoolean()).isTrue();
        assertThat(genericDiagnostics.at(
                "/evidence/literalRedacted"
        ).asBoolean()).isTrue();
        assertThat(detail.findings().getFirst().evidence().get(0)
                .has("excerpt")).isFalse();
        assertThat(detail.findings().getFirst().evidence().get(0)
                .path("excerptRedacted").asBoolean()).isTrue();
        assertThat(detail.findings().getFirst().details()
                .has("modelReasoning")).isFalse();
        JsonNode expiredResponseBody = objectMapper.valueToTree(detail);
        assertThat(expiredResponseBody.toString())
                .doesNotContain("user-123");
        assertThat(expiredResponseBody.at(
                "/displayMetrics/toneOfVoiceReduction/"
                        + "ruleBreakdown/0/evidence/excerptRedacted"
        ).asBoolean()).isTrue();
        assertThat(detail.findings().getFirst().remediation().status())
                .isEqualTo("NOT_AVAILABLE");
        assertThat(detail.findings().getFirst().remediation().reasonCode())
                .isEqualTo("SOURCE_EXPIRED");
        assertThat(detail.findings().getFirst().remediation().actionCode())
                .isNull();
        assertThat(detail.findings().getFirst().remediation().guidance())
                .isNull();
        assertThat(detail.improvementPlan().path("status").asText())
                .isEqualTo("NOT_AVAILABLE");
        assertThat(detail.improvementPlan().path("reasonCode").asText())
                .isEqualTo("SOURCE_EXPIRED");
        verify(artifacts, never()).readContentRevision(any(), any(), any());
    }

    @Test
    void failedIndividualRevisionRendersUnavailablePlanAndTechnicalRetry() {
        var improvement = objectMapper.createObjectNode();
        improvement.put("status", "NOT_AVAILABLE");
        improvement.put(
                "reasonCode",
                "SEMANTIC_EVALUATION_INCOMPLETE"
        );
        improvement.putNull("summary");
        improvement.putArray("orderedFindingIds");
        improvement.put("generatedRewriteAvailable", false);
        improvement.put("definitionVersion", "push-remediation-v1");
        when(details.find(
                PROJECT_ID,
                RUN_ID,
                ROW_ID,
                EVALUATION_ID
        )).thenReturn(Mono.just(snapshot(
                List.of(),
                SourceState.AVAILABLE,
                ContentVisibility.AVAILABLE,
                RUN_ID,
                EVALUATION_ID,
                EvaluationTrigger.SAME_CONTENT,
                RowEvaluationStatus.FAILED,
                false,
                improvement
        )));
        when(artifacts.readContentRevision(
                eq(PROJECT_ID),
                eq(RUN_ID),
                any()
        )).thenReturn(Mono.just(new NormalizedContent(
                "Safe title",
                "Safe description"
        )));

        var detail = service.revision(
                RUN_ID,
                ROW_ID,
                EVALUATION_ID
        ).block();

        assertThat(detail).isNotNull();
        assertThat(detail.evaluationStatus())
                .isEqualTo(RowEvaluationStatus.FAILED);
        assertThat(detail.contributesToBatchVerdict()).isFalse();
        assertThat(detail.improvementPlan().path("status").asText())
                .isEqualTo("NOT_AVAILABLE");
        assertThat(detail.improvementPlan().path("reasonCode").asText())
                .isEqualTo("SEMANTIC_EVALUATION_INCOMPLETE");
        assertThat(detail.allowedActions())
                .filteredOn(action -> action.code().equals(
                        "RETRY_TECHNICAL_FAILURE"
                ))
                .singleElement()
                .satisfies(action -> {
                    assertThat(action.enabled()).isTrue();
                    assertThat(action.disabledReason()).isNull();
                });
    }

    @Test
    void reviewUsesTrustedActorExactVersionAndRevisionCoordinates() {
        ReviewResult result = new ReviewResult(
                EVALUATION_ID,
                ReviewAction.BLOCK_ROW,
                null,
                Verdict.REVIEW,
                Verdict.BLOCK,
                DetailReviewState.OVERRIDDEN,
                3,
                NOW
        );
        when(details.review(any())).thenReturn(Mono.just(result));

        ReviewResult actual = service.review(
                RUN_ID,
                ROW_ID,
                EVALUATION_ID,
                2,
                ReviewAction.BLOCK_ROW,
                null,
                "Release policy requires a block",
                "b".repeat(64)
        ).block();

        assertThat(actual).isEqualTo(result);
        assertThat(actual.etag()).isEqualTo("\"push-review-3\"");
        ArgumentCaptor<ReviewCommand> command =
                ArgumentCaptor.forClass(ReviewCommand.class);
        verify(details).review(command.capture());
        assertThat(command.getValue().projectId()).isEqualTo(PROJECT_ID);
        assertThat(command.getValue().runId()).isEqualTo(RUN_ID);
        assertThat(command.getValue().rowId()).isEqualTo(ROW_ID);
        assertThat(command.getValue().rowEvaluationId())
                .isEqualTo(EVALUATION_ID);
        assertThat(command.getValue().expectedReviewVersion()).isEqualTo(2);
        assertThat(command.getValue().actorId())
                .isEqualTo("auth0|reviewer");
        assertThat(command.getValue().manualDraftHash())
                .isEqualTo("b".repeat(64));
    }

    private RowDetailSnapshot snapshot(List<FindingDetail> findings) {
        return snapshot(
                findings,
                SourceState.AVAILABLE,
                ContentVisibility.AVAILABLE
        );
    }

    private RowDetailSnapshot snapshot(
            List<FindingDetail> findings,
            SourceState sourceState,
            ContentVisibility contentVisibility
    ) {
        return snapshot(
                findings,
                sourceState,
                contentVisibility,
                RUN_ID
        );
    }

    private RowDetailSnapshot snapshot(
            List<FindingDetail> findings,
            SourceState sourceState,
            ContentVisibility contentVisibility,
            UUID artifactRunId
    ) {
        return snapshot(
                findings,
                sourceState,
                contentVisibility,
                artifactRunId,
                EVALUATION_ID
        );
    }

    private RowDetailSnapshot snapshot(
            List<FindingDetail> findings,
            SourceState sourceState,
            ContentVisibility contentVisibility,
            UUID artifactRunId,
            UUID latestEvaluationId
    ) {
        return snapshot(
                findings,
                sourceState,
                contentVisibility,
                artifactRunId,
                latestEvaluationId,
                EvaluationTrigger.BATCH_INITIAL,
                RowEvaluationStatus.COMPLETED,
                true,
                null
        );
    }

    private RowDetailSnapshot snapshot(
            List<FindingDetail> findings,
            SourceState sourceState,
            ContentVisibility contentVisibility,
            UUID artifactRunId,
            UUID latestEvaluationId,
            EvaluationTrigger trigger,
            RowEvaluationStatus evaluationStatus,
            boolean contributesToBatchVerdict,
            com.fasterxml.jackson.databind.JsonNode storedImprovement
    ) {
        var display = objectMapper.createObjectNode();
        display.set(
                "dimensions",
                objectMapper.valueToTree(Map.of(
                        "clarity",
                        BigDecimal.valueOf(74)
                ))
        );
        display.put("exactContentGroupSize", 1);
        display.put("recipientGroupSize", 1);
        display.put("semanticClusterId", CLUSTER_ID.toString());
        display.put("semanticClusterSize", 3);
        display.put("semanticNearDuplicate", true);
        display.putNull("recipientGroupFingerprint");
        display.putNull("exactContentGroupFingerprint");
        var toneOfVoice = display.putObject("toneOfVoiceReduction");
        var toneRule = toneOfVoice.putArray("ruleBreakdown").addObject();
        var toneEvidence = toneRule.putObject("evidence");
        toneEvidence.put("field", "TITLE");
        toneEvidence.put("offsetUnit", "UTF16_CODE_UNIT");
        toneEvidence.put("startInclusive", 0);
        toneEvidence.put("endExclusive", 8);
        toneEvidence.put("excerpt", "user-123");
        var genericDiagnostics = display.putObject(
                "customEvaluatorDiagnostics"
        );
        genericDiagnostics.put("evaluatorCode", "CUSTOM_CLARITY");
        genericDiagnostics.put("score", 73);
        genericDiagnostics.put("applicable", true);
        genericDiagnostics.put("modelResponse", "private model response");
        var genericEvidence = genericDiagnostics.putObject("evidence");
        genericEvidence.put("field", "TITLE");
        genericEvidence.put("startInclusive", 0);
        genericEvidence.put("endExclusive", 8);
        genericEvidence.put("excerpt", "user-123");
        genericEvidence.put("literal", "private source literal");
        var improvement = storedImprovement != null
                ? storedImprovement.deepCopy()
                : findings.isEmpty()
                ? objectMapper.valueToTree(Map.of(
                        "status",
                        "NOT_APPLICABLE",
                        "reasonCode",
                        "NO_ACTION_REQUIRED",
                        "orderedFindingIds",
                        List.of(),
                        "generatedRewriteAvailable",
                        false,
                        "definitionVersion",
                        "push-remediation-v1"
                ))
                : objectMapper.valueToTree(Map.of(
                        "status",
                        "AVAILABLE",
                        "summary",
                        "Сначала: удалите внутренний идентификатор.",
                        "orderedFindingIds",
                        findings.stream()
                                .map(FindingDetail::id)
                                .toList(),
                        "generatedRewriteAvailable",
                        false,
                        "definitionVersion",
                        "push-remediation-v1"
                ));
        RevisionSummary history = new RevisionSummary(
                EVALUATION_ID,
                1,
                null,
                trigger,
                evaluationStatus,
                contributesToBatchVerdict,
                evaluationStatus == RowEvaluationStatus.FAILED
                        ? null
                        : Verdict.REVIEW,
                evaluationStatus == RowEvaluationStatus.FAILED
                        ? null
                        : Verdict.REVIEW,
                0,
                evaluationStatus == RowEvaluationStatus.FAILED
                        ? null
                        : BigDecimal.valueOf(74),
                CacheStatus.BYPASSED,
                "owner",
                NOW.minusSeconds(10),
                NOW.minusSeconds(5)
        );
        return new RowDetailSnapshot(
                RUN_ID,
                ROW_ID,
                EVALUATION_ID,
                null,
                EVALUATION_ID,
                latestEvaluationId,
                artifactRunId,
                ARTIFACT_ID,
                1,
                trigger,
                evaluationStatus,
                contributesToBatchVerdict,
                4,
                0,
                SemanticCachePolicy.BYPASS,
                CacheStatus.BYPASSED,
                null,
                17,
                "a".repeat(64),
                "c".repeat(64),
                "ANDROID",
                "FCM",
                "android-v1",
                new ProviderLimitProfile(
                        "FCM",
                        "android-v1",
                        65,
                        240,
                        null,
                        null,
                        null,
                        null,
                        null,
                        0
                ),
                sourceState,
                contentVisibility,
                evaluationStatus == RowEvaluationStatus.FAILED
                        ? null
                        : Verdict.REVIEW,
                evaluationStatus == RowEvaluationStatus.FAILED
                        ? null
                        : Verdict.REVIEW,
                evaluationStatus == RowEvaluationStatus.FAILED
                        ? null
                        : BigDecimal.valueOf(74),
                evaluationStatus == RowEvaluationStatus.FAILED
                        ? null
                        : findings.isEmpty()
                        ? Severity.HIGH
                        : Severity.CRITICAL,
                evaluationStatus != RowEvaluationStatus.FAILED,
                evaluationStatus == RowEvaluationStatus.FAILED
                        ? SemanticState.FAILED
                        : SemanticState.COMPLETED,
                evaluationStatus == RowEvaluationStatus.FAILED
                        ? List.of()
                        : List.of(new SemanticStageDetail(
                        UUID.fromString(
                                "65000000-0000-0000-0000-000000000005"
                        ),
                        "TONE_SAFETY_CLASSIFY",
                        null,
                        null,
                        null,
                        null,
                        null,
                        1,
                        "COMPLETED",
                        "f".repeat(64),
                        "prompt-v1",
                        "rubric-v1",
                        "tone-safety-v1",
                        UUID.fromString(
                                "66000000-0000-0000-0000-000000000006"
                        ),
                        null,
                        32,
                        12,
                        75,
                        NOW.minusSeconds(8),
                        NOW.minusSeconds(7)
                )),
                evaluationStatus == RowEvaluationStatus.FAILED
                        ? "UNREVIEWED"
                        : "PENDING",
                display,
                improvement,
                "1",
                "rules-v1",
                null,
                null,
                null,
                null,
                "push-remediation-v1",
                "d".repeat(64),
                "e".repeat(64),
                NOW.minusSeconds(5),
                findings,
                List.of(history)
        );
    }

    private FindingDetail sensitiveFinding() {
        return new FindingDetail(
                UUID.randomUUID(),
                "RECIPIENT_ID_EXPOSED",
                Severity.CRITICAL,
                "DETERMINISTIC",
                true,
                objectMapper.valueToTree(List.of(Map.of(
                        "field",
                        ContentField.TITLE.name(),
                        "startCodePoint",
                        0,
                        "endCodePoint",
                        8,
                        "excerpt",
                        "user-123",
                        "excerptHash",
                        "f".repeat(64)
                ))),
                objectMapper.createObjectNode().put(
                        "modelReasoning",
                        "private model reasoning"
                ),
                "RULE_RECIPIENT_ID_EXPOSED",
                "NOT_REQUIRED",
                FindingResolution.OPEN,
                new RemediationDetail(
                        "AVAILABLE",
                        null,
                        "REMOVE_RECIPIENT_IDENTIFIER",
                        List.of("title"),
                        "Удалите внутренний идентификатор получателя "
                                + "из текста.",
                        objectMapper.valueToTree(List.of(
                                "DO_NOT_AUTO_APPLY"
                        )),
                        false,
                        "RULE_TEMPLATE",
                        "VALIDATED",
                        "push-remediation-v1"
                )
        );
    }

    private Run run() {
        return new Run(
                RUN_ID,
                PROJECT_ID,
                "owner",
                "pushquality://source",
                "d".repeat(64),
                new Preflight(
                        PreflightStatus.READY,
                        "UTF-8",
                        ",",
                        List.of("user_id", "title", "description"),
                        1,
                        20,
                        List.of(),
                        new ColumnMapping(
                                "user_id",
                                "title",
                                "description"
                        ),
                        List.of()
                ),
                UUID.randomUUID(),
                1,
                RunStatus.COMPLETED,
                1,
                1,
                1,
                74.0,
                Verdict.REVIEW.name(),
                0,
                NOW.minusSeconds(30),
                NOW.minusSeconds(29),
                NOW.minusSeconds(20),
                NOW.minusSeconds(5),
                NOW.minusSeconds(5),
                null,
                RunType.INITIAL,
                2,
                "e".repeat(64),
                "f".repeat(64)
        );
    }
}
