package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrant;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclGrantResolver;
import com.svedentsov.qa.agent.orchestration.security.WorkflowAclProperties;
import com.svedentsov.qa.agent.orchestration.security.WorkflowSecurityContext;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeApprovalExecutionPrincipalTest {

    @Test
    void adminReviewerCannotElevateOriginalExecutorAndRevokedGrantCannotBecomeBasePermission() {
        AgentRuntimeApprovalExecutionPrincipal original = AgentRuntimeApprovalExecutionPrincipal.from(Map.of(
                "username", "requester@example.test",
                "userId", "requester-1",
                "trustLevel", "SERVER_FIXED",
                "roles", List.of("ROLE_QA"),
                "basePermissions", List.of("BASE_READ"),
                "workflowGrant", Map.of(
                        "permissions", List.of("MASKING_APPROVE"),
                        "readScopes", List.of("DATABASE:SCHEMA"),
                        "writeScopes", List.of("DATABASE:MASKED-SUBSET"),
                        "provenance", List.of("requester-mask-rule")
                ),
                "projectIds", List.of(),
                "tenantIds", List.of()
        ));
        RequestIdentity adminReviewer = RequestIdentity.serverFixed(
                "admin@example.test", "admin-1", List.of("ROLE_ADMIN"),
                List.of("AGENT_RUNTIME_APPROVAL_REVIEW", "SUPERUSER"), List.of(), List.of()
        );
        WorkflowAclGrant effectiveGrant = original.effectiveGrant(resolverWithMaskingGrant());
        RequestIdentity executionIdentity = original.effectiveIdentity(effectiveGrant);

        assertThat(adminReviewer.roles()).contains("ROLE_ADMIN");
        assertThat(executionIdentity.username()).isEqualTo("requester@example.test");
        assertThat(executionIdentity.roles()).containsExactly("ROLE_QA");
        assertThat(executionIdentity.permissions())
                .containsExactly("BASE_READ", "MASKING_APPROVE")
                .doesNotContain("AGENT_RUNTIME_APPROVAL_REVIEW", "SUPERUSER");

        Map<String, Object> resumedPayload = WorkflowSecurityContext.applyAuthoritativeIdentity(
                Map.of("mode", "AGENT"),
                original.identity(),
                effectiveGrant
        );
        AgentRuntimeApprovalExecutionPrincipal nested = AgentRuntimeApprovalExecutionPrincipal.from(
                new AgentRuntimeState(
                        null,
                        new AgentContext(resumedPayload),
                        null,
                        List.of(),
                        0
                )
        );
        assertThat(nested.basePermissions()).containsExactly("BASE_READ");
        assertThat(nested.originalGrant().permissions()).containsExactly("MASKING_APPROVE");

        WorkflowAclGrant revoked = nested.effectiveGrant(new WorkflowAclGrantResolver(new WorkflowAclProperties()));
        assertThat(revoked).isEqualTo(WorkflowAclGrant.empty());
        assertThat(nested.effectiveIdentity(revoked).permissions())
                .containsExactly("BASE_READ")
                .doesNotContain("MASKING_APPROVE");
    }

    @Test
    void parsingNormalizesRoleAndPermissionListsButPreservesScopeIdentifiers() {
        AgentRuntimeApprovalExecutionPrincipal principal = AgentRuntimeApprovalExecutionPrincipal.from(Map.of(
                "username", "alice",
                "userId", "user-1",
                "trustLevel", "NOT_A_TRUST_LEVEL",
                "roles", "role_qa, ROLE_reviewer  role_qa",
                "basePermissions", "test_read; test_write test_read",
                "workflowGrant", Map.of(
                        "permissions", "masking_approve masking_approve",
                        "readScopes", List.of("schema:a", "schema:a", " "),
                        "writeScopes", List.of("subset:a"),
                        "provenance", List.of("grant-a", "grant-a")
                ),
                "projectIds", List.of(" project-a ", "project-a", " "),
                "tenantIds", List.of("tenant-a", " tenant-a ")
        ));

        assertThat(principal.present()).isTrue();
        assertThat(principal.trustLevel()).isEqualTo(RequestIdentity.TrustLevel.CLIENT_ASSERTED);
        assertThat(principal.roles()).containsExactly("ROLE_QA", "ROLE_REVIEWER");
        assertThat(principal.basePermissions()).containsExactly("TEST_READ", "TEST_WRITE");
        assertThat(principal.originalGrant().permissions()).containsExactly("masking_approve", "masking_approve");
        assertThat(principal.originalGrant().readScopes()).containsExactly("schema:a", "schema:a");
        assertThat(principal.projectIds()).containsExactly("project-a");
        assertThat(principal.tenantIds()).containsExactly("tenant-a");
        assertThat(principal.toMap())
                .containsEntry("username", "alice")
                .containsEntry("trustLevel", "CLIENT_ASSERTED");
    }

    @Test
    void emptyOrMissingIdentityCannotCreateAnExecutionPrincipalOrPermissions() {
        AgentRuntimeApprovalExecutionPrincipal fromNullMap = AgentRuntimeApprovalExecutionPrincipal.from((Map<String, Object>) null);
        AgentRuntimeApprovalExecutionPrincipal fromMissingState = AgentRuntimeApprovalExecutionPrincipal.from((AgentRuntimeState) null);

        assertThat(fromNullMap.present()).isFalse();
        assertThat(fromNullMap.identity().trustedForWorkflow()).isFalse();
        assertThat(fromNullMap.effectiveGrant(null)).isEqualTo(WorkflowAclGrant.empty());
        assertThat(fromNullMap.effectiveIdentity(null).permissions()).isEmpty();
        assertThat(fromMissingState.present()).isFalse();
        assertThat(fromMissingState.roles()).isEmpty();
        assertThat(fromMissingState.projectIds()).isEmpty();
    }

    @Test
    void userIdAloneIsPresentAndNullCollectionsAreNormalized() {
        AgentRuntimeApprovalExecutionPrincipal principal = new AgentRuntimeApprovalExecutionPrincipal(
                " ",
                " user-2 ",
                null,
                null,
                null,
                null,
                null,
                null
        );

        assertThat(principal.present()).isTrue();
        assertThat(principal.trustLevel()).isEqualTo(RequestIdentity.TrustLevel.CLIENT_ASSERTED);
        assertThat(principal.roles()).isEmpty();
        assertThat(principal.basePermissions()).isEmpty();
        assertThat(principal.originalGrant()).isEqualTo(WorkflowAclGrant.empty());
        assertThat(principal.projectIds()).isEmpty();
        assertThat(principal.tenantIds()).isEmpty();
    }

    @Test
    void stateParserSupportsLegacyPermissionsAndMissingContext() {
        AgentRuntimeApprovalExecutionPrincipal missingContext = AgentRuntimeApprovalExecutionPrincipal.from(
                new AgentRuntimeState(null, null, null, List.of(), 0));
        AgentRuntimeApprovalExecutionPrincipal legacy = AgentRuntimeApprovalExecutionPrincipal.from(
                new AgentRuntimeState(
                        null,
                        new AgentContext(Map.of(
                                "requestIdentity", Map.of(
                                        "username", "legacy",
                                        "permissions", java.util.Arrays.asList("legacy_read", null, " "),
                                        "trustLevel", " "
                                )
                        )),
                        null,
                        List.of(),
                        0
                ));

        assertThat(missingContext.present()).isFalse();
        assertThat(legacy.basePermissions()).containsExactly("LEGACY_READ");
        assertThat(legacy.trustLevel()).isEqualTo(RequestIdentity.TrustLevel.CLIENT_ASSERTED);
    }

    private WorkflowAclGrantResolver resolverWithMaskingGrant() {
        WorkflowAclProperties.GrantRule rule = new WorkflowAclProperties.GrantRule();
        rule.setSubjects(List.of("requester@example.test", "requester-1"));
        rule.setAuthorities(List.of("ROLE_QA"));
        rule.setPermissions(List.of("MASKING_APPROVE"));
        rule.setReadScopes(List.of("DATABASE:SCHEMA"));
        rule.setWriteScopes(List.of("DATABASE:MASKED-SUBSET"));
        WorkflowAclProperties properties = new WorkflowAclProperties();
        Map<String, WorkflowAclProperties.GrantRule> grants = new LinkedHashMap<>();
        grants.put("requester-mask-rule", rule);
        properties.setGrants(grants);
        return new WorkflowAclGrantResolver(properties);
    }
}
