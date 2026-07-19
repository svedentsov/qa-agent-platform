package com.svedentsov.qa.orchestration.runtime.workspace;

import java.util.LinkedHashMap;
import java.util.Map;

/** Stable reason codes for every typed route capability that lacks a real adapter. */
final class WorkspaceJourneyCapabilityDependencyCatalog {

    private static final Map<String, String> CODES = codes();

    private WorkspaceJourneyCapabilityDependencyCatalog() {
    }

    static String missingDependencyCode(String capabilityId) {
        String code = CODES.get(capabilityId);
        if (code == null) {
            throw new IllegalArgumentException("WORKSPACE_JOURNEY_CAPABILITY_DEPENDENCY_UNKNOWN");
        }
        return code;
    }

    static Map<String, String> all() {
        return CODES;
    }

    private static Map<String, String> codes() {
        Map<String, String> result = new LinkedHashMap<>();
        result.put("qa.requirements.analyze", "J1_WORKSPACE_REQUIREMENT_CONTEXT_ADAPTER_MISSING");
        result.put("qa.requirements.risk-model", "J1_WORKSPACE_REQUIREMENT_CONTEXT_ADAPTER_MISSING");
        result.put("qa.tests.draft", "J1_WORKSPACE_REQUIREMENT_CONTEXT_ADAPTER_MISSING");
        result.put("qa.tests.review", "J1_WORKSPACE_REQUIREMENT_CONTEXT_ADAPTER_MISSING");
        result.put("qa.tms.publish", "J1_TRUSTED_TMS_GATEWAY_MISSING");

        result.put("qa.scm.diff-read", "J2_TRUSTED_SCM_GATEWAY_MISSING");
        result.put("qa.regression.impact", "J2_IMPACT_ANALYZER_ADAPTER_MISSING");
        result.put("qa.regression.plan", "J2_AFFECTED_TEST_RESOLVER_MISSING");
        result.put("qa.ci.run", "J2_TRUSTED_CI_GATEWAY_MISSING");

        result.put("qa.run.results-read", "J3_OFFICIAL_RUN_GATEWAY_MISSING");
        result.put("qa.failure.cluster", "J3_FLAKINESS_HISTORY_ADAPTER_MISSING");
        result.put("qa.failure.root-cause", "J3_ROOT_CAUSE_ADAPTER_MISSING");
        result.put("qa.defect.create", "J3_TRUSTED_DEFECT_GATEWAY_MISSING");
        result.put("qa.retest.run", "J3_OFFICIAL_RETEST_GATEWAY_MISSING");

        result.put("qa.ui.charter", "J4_WORKSPACE_CHARTER_ADAPTER_MISSING");
        result.put("qa.ui.browser-session", "J4_ISOLATED_BROWSER_GATEWAY_MISSING");
        result.put("qa.ui.audit", "J4_BROWSER_RECEIPT_VERIFIER_MISSING");
        result.put("qa.ui.finding-review", "J4_HUMAN_REVIEW_VERIFIER_MISSING");

        result.put("qa.security.openapi-read", "J5_TRUSTED_SECURITY_SOURCE_GATEWAY_MISSING");
        result.put("qa.security.rbac-extract", "J5_ACCESS_RULE_MODEL_ADAPTER_MISSING");
        result.put("qa.security.tests-generate", "J5_SECURITY_TEST_CODE_ADAPTER_MISSING");
        result.put("qa.security.sandbox-run", "J5_ISOLATED_SECURITY_SANDBOX_MISSING");

        result.put("qa.test-data.plan", "J6_PRIVACY_POLICY_VERIFIER_MISSING");
        result.put("qa.test-data.synthetic", "J6_TEST_DATA_MATERIALIZER_MISSING");
        result.put("qa.test-data.masked-subset", "J6_MASKED_SOURCE_GATEWAY_MISSING");
        result.put("qa.test-data.validate", "J6_TEST_DATA_VALIDATOR_MISSING");
        result.put("qa.test-data.bind", "J6_TEST_DATA_BINDER_MISSING");
        result.put("qa.test-data.cleanup", "J6_TEST_DATA_STORAGE_GATEWAY_MISSING");
        result.put("qa.test-data.provision", "J6_TEST_DATA_PROVISIONING_COMPOSITION_MISSING");
        result.put("qa.test-data.issue", "J6_TEST_DATA_ISSUANCE_COMPOSITION_MISSING");
        result.put("qa.test-data.assess", "J6_TEST_DATA_LIFECYCLE_READER_MISSING");

        result.put("qa.release.evidence", "J7_RELEASE_EVIDENCE_ADAPTERS_MISSING");
        result.put("qa.release.decision", "J7_RELEASE_GATE_SERVICE_COMPOSITION_MISSING");
        result.put("qa.release.publish", "J7_TRUSTED_RELEASE_PUBLICATION_GATEWAY_MISSING");
        return Map.copyOf(result);
    }
}
