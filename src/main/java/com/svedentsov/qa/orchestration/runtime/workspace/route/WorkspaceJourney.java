package com.svedentsov.qa.orchestration.runtime.workspace.route;

import java.util.Locale;
import java.util.Optional;

/**
 * Семь поддерживаемых сквозных сценариев помощника тестировщика.
 */
public enum WorkspaceJourney {
    J1_REQUIREMENTS_TO_TESTS("J1"),
    J2_IMPACT_REGRESSION("J2"),
    J3_FAILURE_TRIAGE("J3"),
    J4_EXPLORATORY_UI("J4"),
    J5_SECURITY_REVIEW("J5"),
    J6_TEST_DATA("J6"),
    J7_RELEASE_GATE("J7");

    private final String id;

    WorkspaceJourney(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    /**
     * Переходное сопоставление старых ключей намерения с новыми сценариями.
     */
    public static Optional<WorkspaceJourney> fromRouteKey(String routeKey) {
        String key = routeKey == null ? "" : routeKey.trim().toUpperCase(Locale.ROOT);
        return switch (key) {
            case "TEST_CASES", "TEST_CASE_CREATION", "TEST_CASE_FULL" -> Optional.of(J1_REQUIREMENTS_TO_TESTS);
            case "TEST_CASE_IMPACT", "TEST_CASE_RECOMMENDATIONS", "TEST_CASE_CICD" -> Optional.of(J2_IMPACT_REGRESSION);
            case "BUG_TRIAGE", "FAILURE_TRIAGE" -> Optional.of(J3_FAILURE_TRIAGE);
            case "UI_UX_AUDIT", "EXPLORATORY_UI" -> Optional.of(J4_EXPLORATORY_UI);
            case "SECURITY_RBAC", "SECURITY_COMPLIANCE", "SECURITY_REVIEW" -> Optional.of(J5_SECURITY_REVIEW);
            case "TEST_DATA_OPERATIONS", "TEST_DATA" -> Optional.of(J6_TEST_DATA);
            case "RELEASE_GATE", "RELEASE_READINESS" -> Optional.of(J7_RELEASE_GATE);
            default -> Optional.empty();
        };
    }
}
