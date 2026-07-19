package com.svedentsov.qa.orchestration.runtime.workspace.route;

import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType.*;

/**
 * Закрытый перечень возможностей, допустимых в определениях J1-J7.
 */
public final class WorkspaceRouteCapabilities {

    public static final RequiredCapability REQUIREMENT_ANALYSIS = capability("qa.requirements.analyze", SYSTEM_AGENT);
    public static final RequiredCapability RISK_MODEL = capability("qa.requirements.risk-model", SYSTEM_AGENT);
    public static final RequiredCapability TEST_DRAFT = capability("qa.tests.draft", SYSTEM_AGENT);
    public static final RequiredCapability TEST_REVIEW = capability("qa.tests.review", SYSTEM_AGENT);
    public static final RequiredCapability TMS_PUBLISH = capability("qa.tms.publish", PIPELINE, true, true);

    public static final RequiredCapability DIFF_READ = capability("qa.scm.diff-read", TOOL_AGENT);
    public static final RequiredCapability IMPACT_ANALYSIS = capability("qa.regression.impact", SYSTEM_AGENT);
    public static final RequiredCapability REGRESSION_PLAN = capability("qa.regression.plan", SYSTEM_AGENT);
    public static final RequiredCapability CI_RUN = capability("qa.ci.run", PIPELINE, true, true);

    public static final RequiredCapability RUN_RESULTS = capability("qa.run.results-read", TOOL_AGENT);
    public static final RequiredCapability FAILURE_CLUSTER = capability("qa.failure.cluster", SYSTEM_AGENT);
    public static final RequiredCapability ROOT_CAUSE = capability("qa.failure.root-cause", SYSTEM_AGENT);
    public static final RequiredCapability DEFECT_CREATE = capability("qa.defect.create", PIPELINE, true, true);
    public static final RequiredCapability RETEST_RUN = capability("qa.retest.run", PIPELINE, true, true);

    public static final RequiredCapability EXPLORATORY_CHARTER = capability("qa.ui.charter", SYSTEM_AGENT);
    public static final RequiredCapability BROWSER_SESSION = capability("qa.ui.browser-session", TOOL_AGENT, true, false);
    public static final RequiredCapability UI_AUDIT = capability("qa.ui.audit", SYSTEM_AGENT);
    public static final RequiredCapability FINDING_REVIEW = capability("qa.ui.finding-review", SYSTEM_AGENT);

    public static final RequiredCapability OPENAPI_READ = capability("qa.security.openapi-read", TOOL_AGENT);
    public static final RequiredCapability RBAC_EXTRACT = capability("qa.security.rbac-extract", SYSTEM_AGENT);
    public static final RequiredCapability SECURITY_TESTS = capability("qa.security.tests-generate", SYSTEM_AGENT);
    public static final RequiredCapability SECURITY_SANDBOX = capability("qa.security.sandbox-run", PIPELINE, true, false);

    public static final RequiredCapability TEST_DATA_PLAN = capability("qa.test-data.plan", SYSTEM_AGENT);
    public static final RequiredCapability SYNTHETIC_GENERATE = capability("qa.test-data.synthetic", SYSTEM_AGENT);
    public static final RequiredCapability MASKED_SUBSET = capability("qa.test-data.masked-subset", TOOL_AGENT, true, true);
    public static final RequiredCapability DATA_VALIDATE = capability("qa.test-data.validate", TOOL_AGENT);
    public static final RequiredCapability DATA_BIND = capability("qa.test-data.bind", SYSTEM_AGENT, false, true);
    public static final RequiredCapability DATA_CLEANUP = capability("qa.test-data.cleanup", PIPELINE, true, true);
    public static final RequiredCapability TEST_DATA_PROVISION = capability(
        "qa.test-data.provision", PIPELINE, true, true);
    public static final RequiredCapability TEST_DATA_ISSUE = capability(
        "qa.test-data.issue", PIPELINE, true, true);
    public static final RequiredCapability TEST_DATA_ASSESS = capability(
        "qa.test-data.assess", RUNTIME_ACTION);

    public static final RequiredCapability RELEASE_EVIDENCE = capability("qa.release.evidence", TOOL_AGENT);
    public static final RequiredCapability RELEASE_DECISION = capability("qa.release.decision", RUNTIME_ACTION);
    public static final RequiredCapability RELEASE_PUBLISH = capability("qa.release.publish", PIPELINE, true, true);

    private static final Map<String, RequiredCapability> KNOWN = index(List.of(
        REQUIREMENT_ANALYSIS, RISK_MODEL, TEST_DRAFT, TEST_REVIEW, TMS_PUBLISH,
        DIFF_READ, IMPACT_ANALYSIS, REGRESSION_PLAN, CI_RUN,
        RUN_RESULTS, FAILURE_CLUSTER, ROOT_CAUSE, DEFECT_CREATE, RETEST_RUN,
        EXPLORATORY_CHARTER, BROWSER_SESSION, UI_AUDIT, FINDING_REVIEW,
        OPENAPI_READ, RBAC_EXTRACT, SECURITY_TESTS, SECURITY_SANDBOX,
        TEST_DATA_PLAN, SYNTHETIC_GENERATE, MASKED_SUBSET, DATA_VALIDATE, DATA_BIND, DATA_CLEANUP,
        TEST_DATA_PROVISION, TEST_DATA_ISSUE, TEST_DATA_ASSESS,
        RELEASE_EVIDENCE, RELEASE_DECISION, RELEASE_PUBLISH
    ));

    private WorkspaceRouteCapabilities() {
    }

    public static Optional<RequiredCapability> find(String id) {
        return Optional.ofNullable(KNOWN.get(id == null ? "" : id.trim().toLowerCase(java.util.Locale.ROOT)));
    }

    public static List<RequiredCapability> all() {
        return List.copyOf(KNOWN.values());
    }

    private static RequiredCapability capability(String id, AgentCapabilityType type) {
        return capability(id, type, false, false);
    }

    private static RequiredCapability capability(
        String id,
        AgentCapabilityType type,
        boolean externalIntegration,
        boolean writeScope
    ) {
        return new RequiredCapability(id, 1, type, externalIntegration, writeScope);
    }

    private static Map<String, RequiredCapability> index(List<RequiredCapability> capabilities) {
        Map<String, RequiredCapability> indexed = new LinkedHashMap<>();
        for (RequiredCapability capability : capabilities) {
            RequiredCapability previous = indexed.put(capability.id(), capability);
            if (previous != null) {
                throw new IllegalStateException("Повторный id возможности маршрута: " + capability.id());
            }
        }
        return Map.copyOf(indexed);
    }
}
