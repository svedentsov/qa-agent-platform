package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushSemanticRemediationProjector.ServerValidatedFindingScope;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationAction;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationConstraint;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationReason;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationSource;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationMetadata;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .CalibrationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .AbstainReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationPlanOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationSelection;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticRemediationProjectorTest {

    private static final String CANDIDATE = "candidate-1";
    private static final String CALIBRATION_PROFILE =
            "gpt-oss-20b-ru-v1";

    private final PushRemediationDefinitionRegistry registry =
            new PushRemediationDefinitionRegistry();
    private final PushSemanticRemediationProjector projector =
            new PushSemanticRemediationProjector(registry);

    @Test
    void projectsOnlyExactSelectionAndAddsTrustedPersistenceMetadata() {
        var trustedTemplate = registry.render(
                RemediationAction.VERIFY_OR_REMOVE_CLAIM.name(),
                List.of("title"),
                RemediationSource.SEMANTIC_TEMPLATE,
                Locale.ENGLISH
        );
        RemediationSelection selection = new RemediationSelection(
                trustedTemplate.status(),
                trustedTemplate.reasonCode(),
                trustedTemplate.actionCode(),
                List.of(SemanticContentField.TITLE),
                List.of(RemediationConstraint.RESPECT_PROVIDER_LIMIT)
        );

        var projection = projector.project(
                output(selection),
                scope(RemediationAction.VERIFY_OR_REMOVE_CLAIM),
                versions("push-remediation-v1", CALIBRATION_PROFILE),
                calibration(CALIBRATION_PROFILE),
                Locale.ENGLISH
        );

        assertThat(projection.remediation())
                .usingRecursiveComparison()
                .isEqualTo(trustedTemplate);
        assertThat(projection.remediation().source())
                .isEqualTo(RemediationSource.SEMANTIC_TEMPLATE);
        assertThat(projection.remediation().guidance())
                .isEqualTo(
                        "Verify the claim against a source of truth "
                                + "or remove it."
                );
        assertThat(projection.remediation().constraints())
                .contains(
                        RemediationConstraint.KEEP_MANUAL_REVIEW,
                        RemediationConstraint.DO_NOT_AUTO_APPLY
                )
                .doesNotContain(
                        RemediationConstraint.RESPECT_PROVIDER_LIMIT
                );
        assertThat(projection.outputSchemaVersion())
                .isEqualTo("remediation-plan-v1");
        assertThat(projection.recommendationPolicyVersion())
                .isEqualTo("push-remediation-v1");
        assertThat(projection.calibration().calibrationProfileVersion())
                .isEqualTo(CALIBRATION_PROFILE);
        assertThat(projection.toString())
                .contains("guidance=[REDACTED]")
                .doesNotContain(projection.remediation().guidance());
        assertThat(List.of(
                projection.getClass().getDeclaredConstructors()
        )).allMatch(constructor ->
                Modifier.isPrivate(constructor.getModifiers()));
    }

    @Test
    void turnsExplicitAbstentionIntoSafeUnavailableRemediation() {
        RemediationPlanOutput output = new RemediationPlanOutput(
                "remediation-plan-v1",
                List.of(new RemediationItemResult(
                        CANDIDATE,
                        ItemResultStatus.ABSTAIN,
                        null,
                        AbstainReason.INSUFFICIENT_CONTEXT
                ))
        );

        var projection = projector.project(
                output,
                scope(RemediationAction.FIX_LANGUAGE_OR_GRAMMAR),
                versions("push-remediation-v1", CALIBRATION_PROFILE),
                calibration(CALIBRATION_PROFILE),
                Locale.ENGLISH
        );

        assertThat(projection.remediation().status())
                .isEqualTo(RemediationStatus.NOT_AVAILABLE);
        assertThat(projection.remediation().reasonCode())
                .isEqualTo(
                        RemediationReason.SEMANTIC_EVALUATION_INCOMPLETE
                );
        assertThat(projection.remediation().actionCode()).isNull();
        assertThat(projection.remediation().guidance()).isNull();
        assertThat(projection.remediation().source())
                .isEqualTo(RemediationSource.SEMANTIC_TEMPLATE);
    }

    @Test
    void canonicalizesSelectionFromValidatedBackendScope() {
        RemediationSelection untrusted = new RemediationSelection(
                RemediationStatus.NEEDS_CONTEXT,
                RemediationReason.REFERENCE_SOURCE_MISSING,
                RemediationAction.VERIFY_OR_REMOVE_CLAIM,
                List.of(SemanticContentField.TITLE),
                List.of(RemediationConstraint.DO_NOT_AUTO_APPLY)
        );

        RemediationPlanOutput canonical =
                projector.canonicalizeSelection(
                        output(untrusted),
                        scope(RemediationAction
                                .CLARIFY_BENEFIT_AND_ACTION)
                );

        assertThat(canonical.results()).singleElement()
                .satisfies(result -> {
                    assertThat(result.status())
                            .isEqualTo(ItemResultStatus.COMPLETED);
                    assertThat(result.abstainReason()).isNull();
                    assertThat(result.selection().status())
                            .isEqualTo(RemediationStatus.AVAILABLE);
                    assertThat(result.selection().reasonCode()).isNull();
                    assertThat(result.selection().actionCode())
                            .isEqualTo(RemediationAction
                                    .CLARIFY_BENEFIT_AND_ACTION);
                    assertThat(result.selection().targetFields())
                            .containsExactly(SemanticContentField.TITLE);
                    assertThat(result.selection().constraintCodes())
                            .contains(
                                    RemediationConstraint
                                            .KEEP_MANUAL_REVIEW,
                                    RemediationConstraint.DO_NOT_AUTO_APPLY
                            );
                });

        RemediationPlanOutput abstained = new RemediationPlanOutput(
                "remediation-plan-v1",
                List.of(new RemediationItemResult(
                        CANDIDATE,
                        ItemResultStatus.ABSTAIN,
                        null,
                        AbstainReason.INSUFFICIENT_CONTEXT
                ))
        );
        assertThat(projector.canonicalizeSelection(
                abstained,
                scope(RemediationAction.FIX_LANGUAGE_OR_GRAMMAR)
        ).results().getFirst().selection().actionCode())
                .isEqualTo(RemediationAction.FIX_LANGUAGE_OR_GRAMMAR);
    }

    @Test
    void rejectsUnapprovedActionsFactsAndPinnedVersions() {
        var trustedTemplate = registry.render(
                RemediationAction.FIX_LANGUAGE_OR_GRAMMAR.name(),
                List.of("title"),
                RemediationSource.SEMANTIC_TEMPLATE,
                Locale.ENGLISH
        );
        RemediationSelection exactSelection =
                new RemediationSelection(
                        trustedTemplate.status(),
                        trustedTemplate.reasonCode(),
                        trustedTemplate.actionCode(),
                        List.of(SemanticContentField.TITLE),
                        trustedTemplate.constraints()
                );
        RemediationSelection inventedFact = new RemediationSelection(
                RemediationStatus.NOT_AVAILABLE,
                RemediationReason.SOURCE_EXPIRED,
                null,
                List.of(),
                List.of()
        );
        RemediationSelection wrongAction = new RemediationSelection(
                RemediationStatus.AVAILABLE,
                null,
                RemediationAction.REPLACE_PRESSURE_WITH_NEUTRAL_CTA,
                List.of(SemanticContentField.TITLE),
                List.of(RemediationConstraint.DO_NOT_AUTO_APPLY)
        );

        assertRejected(
                output(inventedFact),
                scope(RemediationAction.FIX_LANGUAGE_OR_GRAMMAR),
                versions("push-remediation-v1", CALIBRATION_PROFILE),
                calibration(CALIBRATION_PROFILE),
                "STATUS_OUT_OF_SCOPE"
        );
        assertRejected(
                output(wrongAction),
                scope(RemediationAction.FIX_LANGUAGE_OR_GRAMMAR),
                versions("push-remediation-v1", CALIBRATION_PROFILE),
                calibration(CALIBRATION_PROFILE),
                "ACTION_OUT_OF_SCOPE_REPLACE_PRESSURE_WITH_NEUTRAL_CTA"
        );
        assertRejected(
                output(exactSelection),
                scope(RemediationAction.FIX_LANGUAGE_OR_GRAMMAR),
                versions("untrusted-policy-v2", CALIBRATION_PROFILE),
                calibration(CALIBRATION_PROFILE),
                "PINNED_VERSION_MISMATCH"
        );
        assertRejected(
                output(exactSelection),
                scope(RemediationAction.FIX_LANGUAGE_OR_GRAMMAR),
                versions("push-remediation-v1", "foreign-calibration-v1"),
                calibration(CALIBRATION_PROFILE),
                "PINNED_VERSION_MISMATCH"
        );
    }

    private void assertRejected(
            RemediationPlanOutput output,
            ServerValidatedFindingScope scope,
            PushSemanticBatchVersions versions,
            PushSemanticCalibrationReceipt calibration,
            String diagnosticCode
    ) {
        assertThatThrownBy(() -> projector.project(
                output,
                scope,
                versions,
                calibration,
                Locale.ENGLISH
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessage(
                        "semantic remediation does not match backend policy"
                )
                .isInstanceOfSatisfying(
                        PushSemanticRemediationProjector
                                .SelectionRejectedException.class,
                        failure -> assertThat(failure.diagnosticCode())
                                .isEqualTo(diagnosticCode)
                );
    }

    private static RemediationPlanOutput output(
            RemediationSelection selection
    ) {
        return new RemediationPlanOutput(
                "remediation-plan-v1",
                List.of(new RemediationItemResult(
                        CANDIDATE,
                        ItemResultStatus.COMPLETED,
                        selection,
                        null
                ))
        );
    }

    private static ServerValidatedFindingScope scope(
            RemediationAction action
    ) {
        return new ServerValidatedFindingScope(
                CANDIDATE,
                Set.of(action),
                List.of(SemanticContentField.TITLE)
        );
    }

    private static PushSemanticCalibrationReceipt calibration(
            String profileVersion
    ) {
        return new PushSemanticCalibrationReceipt(
                new CalibrationMetadata(
                        CalibrationStatus.UNCALIBRATED,
                        null,
                        profileVersion
                )
        );
    }

    private static PushSemanticBatchVersions versions(
            String remediationPolicyVersion,
            String calibrationProfileVersion
    ) {
        return new PushSemanticBatchVersions(
                "push-content-v1",
                "prompt-v1",
                "1".repeat(64),
                "rubric-v1",
                "2".repeat(64),
                "remediation-plan-v1",
                "3".repeat(64),
                "gpt-oss-20b-local-v1",
                "4".repeat(64),
                calibrationProfileVersion,
                remediationPolicyVersion,
                "push-semantic-batch-sanitizer-v1",
                "content-only-v1"
        );
    }
}
