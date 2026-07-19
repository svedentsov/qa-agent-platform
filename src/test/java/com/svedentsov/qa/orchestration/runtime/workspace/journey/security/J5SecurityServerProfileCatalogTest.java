package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;
import java.util.EnumSet;
import java.util.List;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;
import static org.junit.jupiter.api.Assertions.*;

class J5SecurityServerProfileCatalogTest {

    @Test
    void resolvesOnlyExactScopeAndEveryRequiredFixtureAndBindsOpaqueProfiles() {
        SecurityTestPlan plan = SecurityJourneyTestFixtures.plan(false);
        J5SecuritySandboxProperties properties = configured(plan);
        var catalog = new J5SecurityServerProfileCatalog(properties);

        var resolved = catalog.resolve(SecurityJourneyTestFixtures.sha("allowed-context"),
            SecurityJourneyTestFixtures.scope(), plan, SecurityJourneyTestFixtures.NOW);

        assertEquals(EnvironmentClass.SANDBOX,
            resolved.environment().environmentClass());
        assertEquals("runner-orders-sandbox", resolved.runnerEnvironmentProfileId());
        assertEquals("orders-fixtures-v1", resolved.fixtureProfileId());
        assertEquals("orders-source-v1", resolved.sourceProfileId());
        assertNotEquals(SecurityJourneyTestFixtures.sha("credentials"),
            resolved.environment().credentialProfileHash(),
            "The public environment binds all opaque profiles, not a raw credential reference");
        assertEquals(resolved, catalog.exactStored(
            resolved.environment(), plan, SecurityJourneyTestFixtures.NOW));
    }

    @Test
    void failsClosedWhenOneResourceFixtureIsMissing() {
        SecurityTestPlan plan = SecurityJourneyTestFixtures.plan(false);
        J5SecuritySandboxProperties properties = configured(plan);
        properties.getEnvironments().getFirst().setTargetResourceArtifactHashes(java.util.Set.of());

        IllegalStateException error = assertThrows(IllegalStateException.class,
            () -> new J5SecurityServerProfileCatalog(properties).resolve(
                SecurityJourneyTestFixtures.sha("allowed-context"),
                SecurityJourneyTestFixtures.scope(), plan, SecurityJourneyTestFixtures.NOW));

        assertEquals("J5_RESOURCE_FIXTURES_MISSING", error.getMessage());
    }

    @Test
    void runnerConnectionRejectsPlainExternalHttpAndMissingSecrets() {
        SecurityTestPlan plan = SecurityJourneyTestFixtures.plan(false);
        J5SecuritySandboxProperties properties = configured(plan);
        properties.setRunnerBaseUri(URI.create("http://example.test"));

        SecurityException insecure = assertThrows(SecurityException.class,
            () -> new J5SecurityServerProfileCatalog(properties).runnerConnection());
        assertEquals("J5_RUNNER_ORIGIN_NOT_ALLOWED", insecure.getMessage());

        properties.setRunnerBaseUri(URI.create("https://runner.example.test"));
        properties.setOfficialHmacSecret("");
        IllegalStateException secret = assertThrows(IllegalStateException.class,
            () -> new J5SecurityServerProfileCatalog(properties).runnerConnection());
        assertEquals("J5_RUNNER_HMAC_SECRET_MISSING", secret.getMessage());
    }

    private J5SecuritySandboxProperties configured(SecurityTestPlan plan) {
        var properties = new J5SecuritySandboxProperties();
        properties.setEnabled(true);
        properties.setRunnerBaseUri(URI.create("https://runner.example.test"));
        properties.setRunnerAuthorizationToken("a".repeat(64));
        properties.setOfficialHmacSecret("b".repeat(64));
        properties.setRequestTimeout(Duration.ofMinutes(2));
        var profile = new J5SecuritySandboxProperties.EnvironmentProfile();
        profile.setAllowedEnvironmentArtifactHash(
            SecurityJourneyTestFixtures.sha("allowed-context"));
        profile.setScopeHash(SecurityJourneyTestFixtures.scope().scopeHash());
        profile.setEnvironmentId("orders-security-sandbox");
        profile.setEnvironmentClass(EnvironmentClass.SANDBOX);
        profile.setTargetBaseUrlHash(SecurityJourneyTestFixtures.sha("target-url"));
        profile.setCredentialProfileHash(SecurityJourneyTestFixtures.sha("credentials"));
        profile.setRunnerEnvironmentProfileId("runner-orders-sandbox");
        profile.setFixtureProfileId("orders-fixtures-v1");
        profile.setSourceProfileId("orders-source-v1");
        profile.setExpiresAt(SecurityJourneyTestFixtures.NOW.plusSeconds(3600));
        profile.setAllowedScenarioKinds(EnumSet.allOf(ScenarioKind.class));
        profile.setPersonaArtifactHashes(plan.scenarios().stream()
            .map(SecurityScenario::personaArtifactHash).collect(java.util.stream.Collectors.toSet()));
        profile.setTargetResourceArtifactHashes(plan.scenarios().stream()
            .map(SecurityScenario::targetResourceArtifactHash).filter(value -> !value.isBlank())
            .collect(java.util.stream.Collectors.toSet()));
        properties.setEnvironments(List.of(profile));
        return properties;
    }
}
