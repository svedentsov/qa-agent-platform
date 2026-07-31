package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationCorpus
        .CalibrationCase;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness
        .CalibrationObservation;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationHarness
        .OracleMismatchDiagnostic;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderCalibrationRunner
        .OracleMismatchDiagnostics;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Deterministic oracle-mismatch projection shared by calibration workflows. */
final class PushSemanticCalibrationDiagnostics {

    private final PushSemanticCalibrationHarness harness;

    PushSemanticCalibrationDiagnostics(
            PushSemanticCalibrationHarness harness
    ) {
        this.harness = Objects.requireNonNull(harness, "harness");
    }

    OracleMismatchSummary summarize(
            SemanticTaskType taskType,
            List<CalibrationCase> cases,
            List<CalibrationObservation> observations
    ) {
        Map<String, CalibrationCase> byId = cases.stream()
                .collect(java.util.stream.Collectors.toUnmodifiableMap(
                        CalibrationCase::caseId,
                        value -> value
                ));
        List<OracleMismatchDiagnostic> all = observations.stream()
                .map(observation -> harness.diagnoseOracleMismatch(
                        taskType,
                        Objects.requireNonNull(
                                byId.get(observation.caseId()),
                                "calibration observation case"
                        ),
                        observation
                ))
                .flatMap(java.util.Optional::stream)
                .sorted(Comparator
                        .comparing(OracleMismatchDiagnostic::caseId)
                        .thenComparingInt(
                                OracleMismatchDiagnostic::repeatNumber
                        ))
                .toList();
        List<String> caseIds = all.stream()
                .map(OracleMismatchDiagnostic::caseId)
                .distinct()
                .sorted()
                .toList();
        return new OracleMismatchSummary(
                caseIds,
                new OracleMismatchDiagnostics(
                        all.size(),
                        all.stream()
                                .limit(PushSemanticProviderCalibrationRunner
                                        .MAX_ORACLE_MISMATCH_DIAGNOSTICS)
                                .toList()
                )
        );
    }

    record OracleMismatchSummary(
            List<String> caseIds,
            OracleMismatchDiagnostics diagnostics
    ) {

        OracleMismatchSummary {
            caseIds = List.copyOf(caseIds);
            diagnostics = Objects.requireNonNull(
                    diagnostics,
                    "diagnostics"
            );
        }
    }
}
