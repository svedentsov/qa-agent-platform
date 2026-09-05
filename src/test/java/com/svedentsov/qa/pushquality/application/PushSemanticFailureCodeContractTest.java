package com.svedentsov.qa.pushquality.application;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticFailureCodeContractTest {

    private static final Pattern MACHINE_LITERAL = Pattern.compile(
        "\\\"([A-Z][A-Z0-9_]{3,})\\\""
    );
    private static final Path APPLICATION = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/application"
    );
    private static final List<String> REFERENCE_VALIDATOR_SOURCES = List.of(
        "PushSemanticOutputValidator.java",
        "PushSemanticReferenceValidator.java",
        "PushConfigurableSemanticOutputValidator.java",
        "PushNumericSemanticOutputValidator.java",
        "PushSemanticLanguageOutputValidator.java",
        "PushSemanticFormatFitFormulaProjector.java",
        "PushPartCoherenceOutputInvariant.java",
        "PushMessageSpecificityDecisionTableInvariant.java",
        "PushProductScenarioOutputInvariant.java"
    );

    @Test
    void everyActiveValidatorFailureCodeFitsPersistedMachineCodeBound()
        throws IOException {
        Set<String> codes = new LinkedHashSet<>();

        for (var violation : PushSemanticProviderResponseGuard
            .ResponseViolation.values()) {
            codes.add(PushSemanticFailureCodes.providerResponse(violation));
        }
        for (var violation : PushSemanticTaskOutputDecoder
            .DecodeViolation.values()) {
            codes.add(PushSemanticFailureCodes.providerOutput(violation));
        }
        for (var violation : PushEvidenceGroundingValidator
            .GroundingViolation.values()) {
            codes.add(PushSemanticFailureCodes.grounding(violation));
        }

        Set<String> referenceDiagnostics = referenceDiagnostics();
        assertThat(referenceDiagnostics)
            .contains(
                PushProductScenarioOutputInvariant.DIAGNOSTIC,
                PushSemanticFormatFitFormulaProjector
                    .EVIDENCE_SOURCE_UNAVAILABLE,
                "CONFIGURABLE_EVALUATOR_"
                    + "PERSONALIZATION_REASON_SCORE_MISMATCH"
            );
        referenceDiagnostics.stream()
            .map(PushSemanticFailureCodes::reference)
            .forEach(codes::add);

        assertThat(codes).isNotEmpty().allSatisfy(code -> {
            assertThat(code).matches("[A-Z][A-Z0-9_]*");
            assertThat(code).hasSizeLessThanOrEqualTo(
                PushSemanticFailureCodes.MAX_LENGTH
            );
        });
    }

    @Test
    void factoryRejectsRatherThanTruncatesUnknownOverlongDiagnostic() {
        assertThatThrownBy(() -> PushSemanticFailureCodes.reference(
            "X".repeat(PushSemanticFailureCodes.MAX_LENGTH)
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("at most 80");
    }

    @Test
    void unknownRuntimeDiagnosticKeepsPhaseAndBoundaryConfirmationBounded() {
        for (var phase : PushSemanticFailureCodes.RuntimePhase.values()) {
            String code = PushSemanticFailureCodes.unknownRuntime(
                phase,
                PushSemanticFailureCodes.Confirmation.UNCONFIRMED,
                PushSemanticFailureCodes.Confirmation.UNCONFIRMED
            );

            assertThat(code)
                .startsWith(PushSemanticFailureCodes.UNKNOWN_RUNTIME_PREFIX)
                .matches("[A-Z][A-Z0-9_]*")
                .hasSizeLessThanOrEqualTo(
                    PushSemanticFailureCodes.MAX_LENGTH
                );
            assertThat(PushSemanticFailureCodes.isUnknownRuntime(code))
                .isTrue();
        }
        assertThat(PushSemanticFailureCodes.isUnknownRuntime(
            "SEMANTIC_UNKNOWN_RUNTIME_BAD VALUE"
        )).isFalse();
    }

    private static Set<String> referenceDiagnostics() throws IOException {
        List<String> sources = new ArrayList<>();
        for (String source : REFERENCE_VALIDATOR_SOURCES) {
            sources.add(Files.readString(APPLICATION.resolve(source)));
        }
        Set<String> diagnostics = new LinkedHashSet<>();
        Matcher matcher = MACHINE_LITERAL.matcher(String.join("\n", sources));
        while (matcher.find()) {
            diagnostics.add(matcher.group(1));
        }
        return diagnostics;
    }
}
