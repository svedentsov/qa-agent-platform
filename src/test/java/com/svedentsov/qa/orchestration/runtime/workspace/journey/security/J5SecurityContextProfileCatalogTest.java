package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.J5SecuritySandboxProperties.EnvironmentProfile;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.DataScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.EnvironmentClass;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.ScenarioKind;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class J5SecurityContextProfileCatalogTest {

    @Test
    void returnsOnlySafeSelectorAndBuildsAnExactOpaqueEnvironmentContext() throws Exception {
        DataScope scope = new DataScope(
                "tenant-a", UUID.randomUUID().toString(), UUID.randomUUID());
        J5SecuritySandboxProperties properties = configured(scope);
        J5SecurityServerProfileCatalog execution =
                new J5SecurityServerProfileCatalog(properties);
        J5SecurityContextProfileCatalog catalog = new J5SecurityContextProfileCatalog(
                properties, execution, new ObjectMapper().findAndRegisterModules());
        Instant now = Instant.parse("2026-07-13T10:00:00Z");

        var views = catalog.available(scope, UUID.fromString(scope.projectId()), now);
        var prepared = catalog.resolve(
                "security-sandbox-a", scope, UUID.fromString(scope.projectId()), now, true);

        assertThat(views).containsExactly(prepared.view());
        String publicJson = new ObjectMapper().writeValueAsString(views);
        assertThat(publicJson).doesNotContain(
                "runner-env-private", "fixture-private", "source-private",
                "actual-environment-private", "d".repeat(64), "e".repeat(64));
        assertThat(prepared.environmentPayload()).doesNotContain(
                "actual-environment-private", "runner-env-private",
                "fixture-private", "source-private", "d".repeat(64), "e".repeat(64));
        assertThat(J5SecurityContextProfileCatalog.matchesArtifactHash(
                properties.getEnvironments().getFirst(), scope, prepared.environmentHash()))
                .isTrue();
    }

    private J5SecuritySandboxProperties configured(DataScope scope) {
        J5SecuritySandboxProperties properties = new J5SecuritySandboxProperties();
        properties.setEnabled(true);
        properties.setRunnerBaseUri(URI.create("http://127.0.0.1:18081"));
        properties.setAllowLoopbackHttp(true);
        properties.setRunnerAuthorizationToken("a".repeat(32));
        properties.setOfficialHmacSecret("b".repeat(32));
        EnvironmentProfile profile = new EnvironmentProfile();
        profile.setContextProfileId("security-sandbox-a");
        profile.setContextProfileLabel("Изолированная среда проверки API");
        profile.setAllowInlineContext(true);
        profile.setContextValidFrom(Instant.parse("2026-07-01T00:00:00Z"));
        profile.setAllowedEnvironmentArtifactHash("c".repeat(64));
        profile.setScopeHash(scope.scopeHash());
        profile.setEnvironmentId("actual-environment-private");
        profile.setEnvironmentClass(EnvironmentClass.SANDBOX);
        profile.setTargetBaseUrlHash("d".repeat(64));
        profile.setCredentialProfileHash("e".repeat(64));
        profile.setRunnerEnvironmentProfileId("runner-env-private");
        profile.setFixtureProfileId("fixture-private");
        profile.setSourceProfileId("source-private");
        profile.setExpiresAt(Instant.parse("2026-08-01T00:00:00Z"));
        profile.setAllowedScenarioKinds(Set.of(
                ScenarioKind.CONTRACT_RESPONSE_SCHEMA,
                ScenarioKind.UNAUTHENTICATED_NEGATIVE,
                ScenarioKind.CROSS_OWNER_IDOR));
        profile.setPersonaArtifactHashes(Set.of("f".repeat(64)));
        profile.setTargetResourceArtifactHashes(Set.of("1".repeat(64)));
        properties.setEnvironments(java.util.List.of(profile));
        return properties;
    }
}
