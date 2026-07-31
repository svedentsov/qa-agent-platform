package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .Remediation;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationAction;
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
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationPlanOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationSelection;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Turns untrusted bounded model selections into backend-owned remediation.
 *
 * <p>The model cannot author guidance, replacement content, policy facts or
 * persistence metadata. Only a selection that exactly matches a
 * server-validated finding scope and the pinned registry definition is
 * projected. An explicit model abstention becomes a safe unavailable
 * remediation.</p>
 */
@Component
public final class PushSemanticRemediationProjector {

    public static final String OUTPUT_SCHEMA_VERSION =
            "remediation-plan-v1";

    private final PushRemediationDefinitionRegistry registry;

    public PushSemanticRemediationProjector(
            PushRemediationDefinitionRegistry registry
    ) {
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    public ValidatedProjection project(
            RemediationPlanOutput output,
            ServerValidatedFindingScope scope,
            PushSemanticBatchVersions versions,
            PushSemanticCalibrationReceipt calibrationReceipt,
            Locale locale
    ) {
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(versions, "versions");
        Objects.requireNonNull(
                calibrationReceipt,
                "calibrationReceipt"
        );
        validatePinnedVersions(output, versions, calibrationReceipt);

        RemediationItemResult result = output.results().getFirst();
        if (!scope.candidateRef().equals(result.candidateRef())) {
            throw rejected("CANDIDATE_REFERENCE_MISMATCH");
        }
        Remediation remediation = result.status() == ItemResultStatus.ABSTAIN
                ? registry.unavailable(
                        RemediationReason.SEMANTIC_EVALUATION_INCOMPLETE,
                        RemediationSource.SEMANTIC_TEMPLATE
                )
                : projectSelection(result.selection(), scope, locale);
        return new ValidatedProjection(
                scope.candidateRef(),
                remediation,
                calibrationReceipt.metadata(),
                versions.outputSchemaVersion(),
                versions.recommendationPolicyVersion()
        );
    }

    /**
     * Replaces the model's bounded selection with the only backend-authorized
     * selection for an already validated finding.
     *
     * <p>The model result still has to decode as the exact task schema and its
     * candidate reference is not repaired. The action, status, reason, target
     * fields and constraints are then derived exclusively from the trusted
     * scope and pinned remediation registry.</p>
     */
    RemediationPlanOutput canonicalizeSelection(
            RemediationPlanOutput output,
            ServerValidatedFindingScope scope
    ) {
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(scope, "scope");
        RemediationItemResult result = output.results().getFirst();
        if (!scope.candidateRef().equals(result.candidateRef())) {
            throw rejected("CANDIDATE_REFERENCE_MISMATCH");
        }
        if (scope.allowedActionCodes().size() != 1) {
            throw rejected("ACTION_SCOPE_NOT_CANONICAL");
        }
        RemediationAction action = scope.allowedActionCodes()
                .iterator()
                .next();
        List<String> targets = scope.targetFields().stream()
                .map(SemanticContentField::wireValue)
                .toList();
        Remediation trusted = registry.render(
                action.name(),
                targets,
                RemediationSource.SEMANTIC_TEMPLATE,
                Locale.ROOT
        );
        if (trusted.status() != RemediationStatus.AVAILABLE
                && trusted.status() != RemediationStatus.NEEDS_CONTEXT) {
            throw rejected("TEMPLATE_UNAVAILABLE");
        }
        RemediationSelection selection = new RemediationSelection(
                trusted.status(),
                trusted.reasonCode(),
                trusted.actionCode(),
                scope.targetFields(),
                trusted.constraints()
        );
        validateSelection(selection, scope);
        return new RemediationPlanOutput(
                output.schemaVersion(),
                List.of(new RemediationItemResult(
                        result.candidateRef(),
                        ItemResultStatus.COMPLETED,
                        selection,
                        null
                ))
        );
    }

    private Remediation projectSelection(
            RemediationSelection selection,
            ServerValidatedFindingScope scope,
            Locale locale
    ) {
        if (selection == null) {
            throw rejected("SELECTION_MISSING");
        }
        if (selection.status() != RemediationStatus.AVAILABLE
                && selection.status()
                != RemediationStatus.NEEDS_CONTEXT) {
            throw rejected("STATUS_OUT_OF_SCOPE");
        }
        if (!scope.allowedActionCodes()
                .contains(selection.actionCode())) {
            throw rejected(
                    "ACTION_OUT_OF_SCOPE_"
                            + selection.actionCode().name()
            );
        }
        if (!scope.targetFields().equals(
                canonicalTargets(selection.targetFields())
        )) {
            throw rejected(
                    "TARGET_FIELDS_OUT_OF_SCOPE_"
                            + targetDiagnostic(selection.targetFields())
            );
        }
        List<String> targets = scope.targetFields().stream()
                .map(SemanticContentField::wireValue)
                .toList();
        Remediation trusted = registry.render(
                selection.actionCode().name(),
                targets,
                RemediationSource.SEMANTIC_TEMPLATE,
                locale
        );
        if (trusted.status() != selection.status()) {
            throw rejected(
                    "TEMPLATE_STATUS_MISMATCH_"
                            + selection.status().name()
            );
        }
        if (trusted.reasonCode() != selection.reasonCode()) {
            throw rejected(
                    "TEMPLATE_REASON_MISMATCH_"
                            + (selection.reasonCode() == null
                            ? "NONE"
                            : selection.reasonCode().name())
            );
        }
        if (trusted.actionCode() != selection.actionCode()) {
            throw rejected("TEMPLATE_ACTION_MISMATCH");
        }
        if (!trusted.targetFields().equals(targets)) {
            throw rejected("TEMPLATE_TARGET_MISMATCH");
        }
        /*
         * Model-selected constraint codes are a bounded structural signal,
         * not persistence authority. The backend template always replaces
         * them with the complete policy-owned constraint set. Requiring a
         * weak model to reproduce that set exactly adds no safety and turns
         * harmless omissions or irrelevant bounded codes into runtime
         * failures.
         */
        return trusted;
    }

    void validateSelection(
            RemediationSelection selection,
            ServerValidatedFindingScope scope
    ) {
        projectSelection(
                selection,
                Objects.requireNonNull(scope, "scope"),
                Locale.ROOT
        );
    }

    private void validatePinnedVersions(
            RemediationPlanOutput output,
            PushSemanticBatchVersions versions,
            PushSemanticCalibrationReceipt calibrationReceipt
    ) {
        CalibrationMetadata calibration = calibrationReceipt.metadata();
        if (!OUTPUT_SCHEMA_VERSION.equals(output.schemaVersion())
                || !output.schemaVersion()
                .equals(versions.outputSchemaVersion())
                || !registry.version()
                .equals(versions.recommendationPolicyVersion())
                || calibration.calibrationStatus()
                == CalibrationStatus.NOT_APPLICABLE
                || !versions.calibrationProfileVersion().equals(
                        calibration.calibrationProfileVersion()
                )) {
            throw rejected("PINNED_VERSION_MISMATCH");
        }
    }

    private static SelectionRejectedException rejected(
            String diagnosticCode
    ) {
        return new SelectionRejectedException(diagnosticCode);
    }

    private static List<SemanticContentField> canonicalTargets(
            List<SemanticContentField> fields
    ) {
        boolean title = fields.contains(SemanticContentField.TITLE);
        boolean description =
                fields.contains(SemanticContentField.DESCRIPTION);
        if (title && description) {
            return List.of(
                    SemanticContentField.TITLE,
                    SemanticContentField.DESCRIPTION
            );
        }
        return title
                ? List.of(SemanticContentField.TITLE)
                : List.of(SemanticContentField.DESCRIPTION);
    }

    private static String targetDiagnostic(
            List<SemanticContentField> fields
    ) {
        boolean title = fields.contains(SemanticContentField.TITLE);
        boolean description =
                fields.contains(SemanticContentField.DESCRIPTION);
        if (title && description) {
            return "TITLE_DESCRIPTION";
        }
        return title ? "TITLE" : "DESCRIPTION";
    }

    /**
     * Safe bounded failure classification for calibration/runtime telemetry.
     *
     * <p>The code identifies only the rejected contract dimension and never
     * includes model output, source content, candidate references, or
     * backend policy values.</p>
     */
    public static final class SelectionRejectedException
            extends IllegalArgumentException {

        private final String diagnosticCode;

        private SelectionRejectedException(String diagnosticCode) {
            super("semantic remediation does not match backend policy");
            this.diagnosticCode = Objects.requireNonNull(
                    diagnosticCode,
                    "diagnosticCode"
            );
        }

        public String diagnosticCode() {
            return diagnosticCode;
        }
    }

    /**
     * Server-authored allowlist for one already validated semantic finding.
     */
    public record ServerValidatedFindingScope(
            String candidateRef,
            Set<RemediationAction> allowedActionCodes,
            List<SemanticContentField> targetFields
    ) {

        public ServerValidatedFindingScope {
            if (candidateRef == null
                    || !candidateRef.matches(
                    "[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}"
            )) {
                throw new IllegalArgumentException(
                        "candidateRef must be a bounded server reference"
                );
            }
            allowedActionCodes = Set.copyOf(allowedActionCodes);
            targetFields = List.copyOf(targetFields);
            if (allowedActionCodes.isEmpty()
                    || allowedActionCodes.size() > 3
                    || allowedActionCodes.stream().anyMatch(Objects::isNull)
                    || targetFields.isEmpty()
                    || targetFields.size() > 2
                    || targetFields.stream().anyMatch(Objects::isNull)
                    || targetFields.stream().distinct().count()
                    != targetFields.size()) {
                throw new IllegalArgumentException(
                        "semantic remediation scope is invalid"
                );
            }
            targetFields = canonicalTargets(targetFields);
        }
    }

    /**
     * Unforgeable outside this projector; safe input for persistence commands.
     */
    public static final class ValidatedProjection {

        private final String candidateRef;
        private final Remediation remediation;
        private final CalibrationMetadata calibration;
        private final String outputSchemaVersion;
        private final String recommendationPolicyVersion;

        private ValidatedProjection(
                String candidateRef,
                Remediation remediation,
                CalibrationMetadata calibration,
                String outputSchemaVersion,
                String recommendationPolicyVersion
        ) {
            this.candidateRef = candidateRef;
            this.remediation = remediation;
            this.calibration = calibration;
            this.outputSchemaVersion = outputSchemaVersion;
            this.recommendationPolicyVersion =
                    recommendationPolicyVersion;
        }

        public String candidateRef() {
            return candidateRef;
        }

        public Remediation remediation() {
            return remediation;
        }

        public CalibrationMetadata calibration() {
            return calibration;
        }

        public String outputSchemaVersion() {
            return outputSchemaVersion;
        }

        public String recommendationPolicyVersion() {
            return recommendationPolicyVersion;
        }

        @Override
        public String toString() {
            return "ValidatedProjection[candidateRef="
                    + candidateRef
                    + ", source=" + remediation.source()
                    + ", definitionVersion="
                    + remediation.definitionVersion()
                    + ", calibrationStatus="
                    + calibration.calibrationStatus()
                    + ", guidance=[REDACTED]]";
        }
    }
}
