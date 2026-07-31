package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationHarness.OracleMismatchDiagnostic;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;

import java.util.stream.Collectors;

/** Prints privacy-safe diagnostics for one bounded held-out smoke. */
public final class PushSemanticProviderHeldOutSmokeLiveMain {

    private PushSemanticProviderHeldOutSmokeLiveMain() {
    }

    public static void main(String[] arguments) {
        if (arguments.length != 3) {
            throw new IllegalArgumentException(
                    "task type, case count and repeat count are required"
            );
        }
        SemanticTaskType taskType = SemanticTaskType.valueOf(arguments[0]);
        int caseCount = Integer.parseInt(arguments[1]);
        int repeatCount = Integer.parseInt(arguments[2]);
        var result = PushSemanticProviderCalibrationLiveMain.heldOutSmoke(
                environment(
                        "PCQG_SEMANTIC_BASE_URL",
                        "http://127.0.0.1:11435"
                ),
                taskType,
                caseCount,
                repeatCount
        );
        System.out.println(
                "PCQG_SEMANTIC_HELD_OUT_SMOKE="
                        + (result.oracleMismatchCaseIds().isEmpty()
                        && result.failures().isEmpty()
                        ? "PASS"
                        : "FAIL")
                        + "|task=" + taskType.name()
                        + "|caseCount=" + result.caseCount()
                        + "|repeatCount=" + result.repeatCount()
                        + "|observationCount="
                        + result.observations().size()
                        + "|failureCount=" + result.failures().size()
                        + "|oracleMismatchCount="
                        + result.oracleMismatchDiagnostics().totalCount()
        );
        result.oracleMismatchDiagnostics().entries().forEach(
                value -> System.out.println(format(value))
        );
    }

    private static String format(OracleMismatchDiagnostic value) {
        return "MISMATCH|caseId=" + value.caseId()
                + "|repeat=" + value.repeatNumber()
                + "|dimensions=" + value.dimensions().stream()
                .map(Enum::name)
                .collect(Collectors.joining(",", "[", "]"))
                + "|expected=" + value.expectedSemanticCode()
                + "|actual=" + value.actualSemanticCode();
    }

    private static String environment(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank()
                ? fallback
                : value.trim();
    }
}
