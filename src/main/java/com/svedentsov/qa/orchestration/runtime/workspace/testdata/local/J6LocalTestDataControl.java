package com.svedentsov.qa.orchestration.runtime.workspace.testdata.local;

import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.AllowedEnvironmentContext;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.DataSchemaContext;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.PrivacyPolicyContext;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.ApprovalClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.IssuedDataset;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.Scope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.TestDataPlan;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Служебная граница композиции J6; строки набора через неё не передаются. */
public interface J6LocalTestDataControl {

    Mono<Scope> resolveScope(
            UUID workspaceId,
            String tenantId,
            UUID projectId,
            UUID sessionId
    );

    Mono<Instant> stableRequestedAt(UUID stepId, Scope scope);

    Mono<Void> registerSpecification(VerifiedSpecification specification);

    Mono<ApprovalClaim> authorizeCleanup(CleanupAuthorization command);

    Mono<Integer> cleanupExpired(int limit);

    record VerifiedSpecification(
            UUID planId,
            Scope scope,
            DataSchemaContext dataSchema,
            PrivacyPolicyContext privacyPolicy,
            AllowedEnvironmentContext allowedEnvironment,
            String schemaArtifactHash,
            String policyArtifactHash,
            String environmentArtifactHash,
            String authorityHash,
            String policyActionHash,
            String policyClaimHash,
            Instant requestedAt
    ) {
        public VerifiedSpecification {
            planId = Objects.requireNonNull(planId, "planId");
            scope = Objects.requireNonNull(scope, "scope");
            dataSchema = Objects.requireNonNull(dataSchema, "dataSchema");
            privacyPolicy = Objects.requireNonNull(privacyPolicy, "privacyPolicy");
            allowedEnvironment = Objects.requireNonNull(allowedEnvironment, "allowedEnvironment");
            schemaArtifactHash = hash(schemaArtifactHash, "schemaArtifactHash");
            policyArtifactHash = hash(policyArtifactHash, "policyArtifactHash");
            environmentArtifactHash = hash(environmentArtifactHash, "environmentArtifactHash");
            authorityHash = hash(authorityHash, "authorityHash");
            policyActionHash = hash(policyActionHash, "policyActionHash");
            policyClaimHash = hash(policyClaimHash, "policyClaimHash");
            requestedAt = Objects.requireNonNull(requestedAt, "requestedAt");
            if (!scope.projectId().equals(allowedEnvironment.projectId())
                    || !dataSchema.schemaHash().matches("[0-9a-f]{64}")
                    || !privacyPolicy.policy().policyHash().matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("J6_VERIFIED_SPECIFICATION_SCOPE_INVALID");
            }
        }
    }

    record CleanupAuthorization(
            TestDataPlan plan,
            IssuedDataset issued,
            String requestedBy,
            String authorityHash,
            Instant requestedAt
    ) {
        public CleanupAuthorization {
            plan = Objects.requireNonNull(plan, "plan");
            issued = Objects.requireNonNull(issued, "issued");
            requestedBy = text(requestedBy, "requestedBy", 160);
            authorityHash = hash(authorityHash, "authorityHash");
            requestedAt = Objects.requireNonNull(requestedAt, "requestedAt");
            if (!plan.envelope().planId().equals(issued.envelope().planId())
                    || !plan.envelope().scope().equals(issued.envelope().scope())) {
                throw new IllegalArgumentException("J6_CLEANUP_AUTHORIZATION_TARGET_INVALID");
            }
        }
    }

    private static String hash(String value, String field) {
        String result = text(value, field, 64).toLowerCase(java.util.Locale.ROOT);
        if (!result.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("J6_CONTROL_HASH_INVALID:" + field);
        }
        return result;
    }

    private static String text(String value, String field, int limit) {
        String result = Objects.requireNonNull(value, field).trim();
        if (result.isEmpty() || result.length() > limit) {
            throw new IllegalArgumentException("J6_CONTROL_TEXT_INVALID:" + field);
        }
        return result;
    }
}
