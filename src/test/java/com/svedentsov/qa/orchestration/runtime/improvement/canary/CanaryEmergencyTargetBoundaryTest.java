package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.EmergencyScope.CANDIDATE;
import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.EmergencyScope.GLOBAL;
import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.EmergencyScope.PROJECT;
import static com.svedentsov.qa.orchestration.runtime.improvement.canary.CanaryContracts.EmergencyScope.TENANT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CanaryEmergencyTargetBoundaryTest {
    private static final String TENANT_ID = "tenant";
    private final UUID projectId = UUID.randomUUID();
    private final UUID candidateId = UUID.randomUUID();

    @Test
    void acceptsEveryConsistentScopeAndMatchesExactPlanCoordinates() {
        assertThat(target(GLOBAL, null, null, null).matches(plan(TENANT_ID, projectId, candidateId))).isTrue();

        CanaryContracts.EmergencyTarget tenant = target(TENANT, TENANT_ID, null, null);
        assertThat(tenant.matches(plan(TENANT_ID, projectId, candidateId))).isTrue();
        assertThat(tenant.matches(plan("other", projectId, candidateId))).isFalse();

        CanaryContracts.EmergencyTarget project = target(PROJECT, TENANT_ID, projectId, null);
        assertThat(project.matches(plan(TENANT_ID, projectId, candidateId))).isTrue();
        assertThat(project.matches(plan("other", projectId, candidateId))).isFalse();
        assertThat(project.matches(plan(TENANT_ID, UUID.randomUUID(), candidateId))).isFalse();

        CanaryContracts.EmergencyTarget candidate = target(CANDIDATE, TENANT_ID, projectId, candidateId);
        assertThat(candidate.matches(plan(TENANT_ID, projectId, candidateId))).isTrue();
        assertThat(candidate.matches(plan("other", projectId, candidateId))).isFalse();
        assertThat(candidate.matches(plan(TENANT_ID, UUID.randomUUID(), candidateId))).isFalse();
        assertThat(candidate.matches(plan(TENANT_ID, projectId, UUID.randomUUID()))).isFalse();
    }

    @Test
    void rejectsEveryExtraneousOrMissingCoordinate() {
        assertInvalid(GLOBAL, TENANT_ID, null, null);
        assertInvalid(GLOBAL, null, projectId, null);
        assertInvalid(GLOBAL, null, null, candidateId);

        assertInvalid(TENANT, null, null, null);
        assertInvalid(TENANT, TENANT_ID, projectId, null);
        assertInvalid(TENANT, TENANT_ID, null, candidateId);

        assertInvalid(PROJECT, null, projectId, null);
        assertInvalid(PROJECT, TENANT_ID, null, null);
        assertInvalid(PROJECT, TENANT_ID, projectId, candidateId);

        assertInvalid(CANDIDATE, null, projectId, candidateId);
        assertInvalid(CANDIDATE, TENANT_ID, null, candidateId);
        assertInvalid(CANDIDATE, TENANT_ID, projectId, null);
        assertThatThrownBy(() -> target(null, null, null, null))
            .isInstanceOf(NullPointerException.class).hasMessageContaining("scope");
    }

    @Test
    void tenantIdentifierIsValidatedWhenPresent() {
        assertThatThrownBy(() -> target(TENANT, " ", null, null))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> target(TENANT, "x".repeat(121), null, null))
            .isInstanceOf(IllegalArgumentException.class);
    }

    private void assertInvalid(
        CanaryContracts.EmergencyScope scope, String tenant, UUID project, UUID candidate
    ) {
        assertThatThrownBy(() -> target(scope, tenant, project, candidate))
            .isInstanceOf(IllegalArgumentException.class);
    }

    private CanaryContracts.EmergencyTarget target(
        CanaryContracts.EmergencyScope scope, String tenant, UUID project, UUID candidate
    ) {
        return new CanaryContracts.EmergencyTarget(scope, tenant, project, candidate);
    }

    private CanaryContracts.CanaryPlan plan(String tenant, UUID project, UUID candidate) {
        CanaryContracts.CanaryPlan plan = mock(CanaryContracts.CanaryPlan.class);
        CanaryContracts.ImprovementScope scope = mock(CanaryContracts.ImprovementScope.class);
        CanaryContracts.CandidateVersion version = mock(CanaryContracts.CandidateVersion.class);
        when(scope.tenantId()).thenReturn(tenant);
        when(scope.projectId()).thenReturn(project);
        when(version.candidateId()).thenReturn(candidate);
        when(plan.scope()).thenReturn(scope);
        when(plan.candidate()).thenReturn(version);
        return plan;
    }
}
