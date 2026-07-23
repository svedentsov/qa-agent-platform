package com.svedentsov.qa.orchestration.runtime.source;

import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SourceAclEvaluatorTest {

    private static final Instant NOW = Instant.parse("2026-07-09T12:00:00Z");
    private static final UUID PROJECT_ID = id("project");
    private static final UUID SPACE_ID = id("space");

    private final SourceAclEvaluator evaluator = new SourceAclEvaluator();

    @Test
    void ownerAlwaysRetainsAccessUsingStableUserIdOrUsername() {
        AgentSourceRecord byUserId = source("user-id", "u-42", SourceAccessScope.OWNER, null, null, null);
        AgentSourceRecord byUsername = source("username", "alice@example.test", SourceAccessScope.SPACE, null, null, SPACE_ID);
        RequestIdentity identity = identity("alice@example.test", "u-42", List.of(), List.of());

        assertThat(evaluator.canRead(identity, byUserId)).isTrue();
        assertThat(evaluator.canRead(identity, byUsername)).isTrue();
    }

    @Test
    void tenantAndProjectScopesUseExplicitIdentityMemberships() {
        AgentSourceRecord tenant = source("tenant", "another-owner", SourceAccessScope.TENANT, "tenant-7", null, null);
        AgentSourceRecord project = source("project", "another-owner", SourceAccessScope.PROJECT, null, PROJECT_ID, null);
        RequestIdentity identity = identity(
                "alice@example.test",
                "u-42",
                List.of(PROJECT_ID.toString()),
                List.of("tenant-7")
        );

        assertThat(evaluator.canRead(identity, tenant)).isTrue();
        assertThat(evaluator.canRead(identity, project)).isTrue();
    }

    @Test
    void failsClosedForMissingIdentityAndUnrepresentedSpaceMembership() {
        AgentSourceRecord ownerOnly = source("owner", "another-owner", SourceAccessScope.OWNER, null, null, null);
        AgentSourceRecord space = source("space", "another-owner", SourceAccessScope.SPACE, null, null, SPACE_ID);
        RequestIdentity identity = identity("alice@example.test", "u-42", List.of(SPACE_ID.toString()), List.of());

        assertThat(evaluator.canRead(null, ownerOnly)).isFalse();
        assertThat(evaluator.canRead(identity, ownerOnly)).isFalse();
        assertThat(evaluator.canRead(identity, space)).isFalse();
    }

    @Test
    void explicitReadGrantUsesImmutableUserIdRatherThanUsername() {
        AgentSourceRecord base = source("shared", "another-owner", SourceAccessScope.OWNER, null, null, null);
        AgentSourceRecord shared = new AgentSourceRecord(
                base.sourceId(), base.ownerId(), base.tenantId(), base.projectId(), base.spaceId(),
                base.accessScope(), base.displayName(), base.normalizedName(), base.aliases(),
                List.of("f834a7df-3359-4a3f-a75a-a3a7c5746083"), base.currentVersionId(),
                base.createdAt(), base.updatedAt(), base.deletedAt()
        );

        assertThat(evaluator.canRead(
                identity("renamed-user", "f834a7df-3359-4a3f-a75a-a3a7c5746083", List.of(), List.of()),
                shared
        )).isTrue();
        assertThat(evaluator.canRead(
                identity("f834a7df-3359-4a3f-a75a-a3a7c5746083", "different-id", List.of(), List.of()),
                shared
        )).isFalse();
    }

    private static AgentSourceRecord source(
            String label,
            String ownerId,
            SourceAccessScope scope,
            String tenantId,
            UUID projectId,
            UUID spaceId
    ) {
        return new AgentSourceRecord(
                id("source-" + label),
                ownerId,
                tenantId,
                projectId,
                spaceId,
                scope,
                label + ".txt",
                label + ".txt",
                List.of(label),
                List.of(),
                id("version-" + label),
                NOW,
                NOW,
                null
        );
    }

    private static RequestIdentity identity(
            String username,
            String userId,
            List<String> projectIds,
            List<String> tenantIds
    ) {
        return new RequestIdentity(username, userId, List.of(), List.of(), projectIds, tenantIds);
    }

    private static UUID id(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
