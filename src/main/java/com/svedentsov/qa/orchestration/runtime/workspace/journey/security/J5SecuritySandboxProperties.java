package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.EnvironmentClass;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.ScenarioKind;

/** Server-only configuration for the real isolated J5 runner. */
@Component
@ConfigurationProperties(prefix = "app.agent-workflow.security-journey.sandbox")
public final class J5SecuritySandboxProperties {

    private boolean enabled;
    private URI runnerBaseUri;
    private String runnerAuthorizationToken = "";
    private String officialHmacSecret = "";
    private String runnerProvider = "j5-isolated-runner";
    private String runnerProject = "qa-security";
    private Duration requestTimeout = Duration.ofMinutes(10);
    private boolean allowLoopbackHttp;
    private List<EnvironmentProfile> environments = new ArrayList<>();

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public URI getRunnerBaseUri() { return runnerBaseUri; }
    public void setRunnerBaseUri(URI runnerBaseUri) { this.runnerBaseUri = runnerBaseUri; }
    public String getRunnerAuthorizationToken() { return runnerAuthorizationToken; }
    public void setRunnerAuthorizationToken(String value) {
        this.runnerAuthorizationToken = value == null ? "" : value;
    }
    public String getOfficialHmacSecret() { return officialHmacSecret; }
    public void setOfficialHmacSecret(String value) {
        this.officialHmacSecret = value == null ? "" : value;
    }
    public String getRunnerProvider() { return runnerProvider; }
    public void setRunnerProvider(String runnerProvider) { this.runnerProvider = runnerProvider; }
    public String getRunnerProject() { return runnerProject; }
    public void setRunnerProject(String runnerProject) { this.runnerProject = runnerProject; }
    public Duration getRequestTimeout() { return requestTimeout; }
    public void setRequestTimeout(Duration requestTimeout) { this.requestTimeout = requestTimeout; }
    public boolean isAllowLoopbackHttp() { return allowLoopbackHttp; }
    public void setAllowLoopbackHttp(boolean allowLoopbackHttp) {
        this.allowLoopbackHttp = allowLoopbackHttp;
    }
    public List<EnvironmentProfile> getEnvironments() { return environments; }
    public void setEnvironments(List<EnvironmentProfile> environments) {
        this.environments = environments == null ? new ArrayList<>() : new ArrayList<>(environments);
    }

    /**
     * Only opaque runner profile identifiers and hashes are kept here. Target URLs,
     * credentials and actual fixture values remain inside the isolated runner.
     */
    public static final class EnvironmentProfile {
        private String contextProfileId = "";
        private String contextProfileLabel = "";
        private boolean allowInlineContext = true;
        private Instant contextValidFrom;
        private String allowedEnvironmentArtifactHash = "";
        private String scopeHash = "";
        private String environmentId = "";
        private EnvironmentClass environmentClass = EnvironmentClass.SANDBOX;
        private String targetBaseUrlHash = "";
        private String credentialProfileHash = "";
        private String runnerEnvironmentProfileId = "";
        private String fixtureProfileId = "";
        private String sourceProfileId = "";
        private Instant expiresAt;
        private Set<ScenarioKind> allowedScenarioKinds = new LinkedHashSet<>();
        private Set<String> personaArtifactHashes = new LinkedHashSet<>();
        private Set<String> targetResourceArtifactHashes = new LinkedHashSet<>();

        /** Safe opaque selector and human-readable label returned by the context API. */
        public String getContextProfileId() { return contextProfileId; }
        public void setContextProfileId(String value) {
            this.contextProfileId = value == null ? "" : value;
        }
        public String getContextProfileLabel() { return contextProfileLabel; }
        public void setContextProfileLabel(String value) {
            this.contextProfileLabel = value == null ? "" : value;
        }
        public boolean isAllowInlineContext() { return allowInlineContext; }
        public void setAllowInlineContext(boolean value) { this.allowInlineContext = value; }
        public Instant getContextValidFrom() { return contextValidFrom; }
        public void setContextValidFrom(Instant value) { this.contextValidFrom = value; }

        public String getAllowedEnvironmentArtifactHash() { return allowedEnvironmentArtifactHash; }
        public void setAllowedEnvironmentArtifactHash(String value) {
            this.allowedEnvironmentArtifactHash = value == null ? "" : value;
        }
        public String getScopeHash() { return scopeHash; }
        public void setScopeHash(String value) { this.scopeHash = value == null ? "" : value; }
        public String getEnvironmentId() { return environmentId; }
        public void setEnvironmentId(String value) { this.environmentId = value == null ? "" : value; }
        public EnvironmentClass getEnvironmentClass() { return environmentClass; }
        public void setEnvironmentClass(EnvironmentClass value) { this.environmentClass = value; }
        public String getTargetBaseUrlHash() { return targetBaseUrlHash; }
        public void setTargetBaseUrlHash(String value) {
            this.targetBaseUrlHash = value == null ? "" : value;
        }
        public String getCredentialProfileHash() { return credentialProfileHash; }
        public void setCredentialProfileHash(String value) {
            this.credentialProfileHash = value == null ? "" : value;
        }
        public String getRunnerEnvironmentProfileId() { return runnerEnvironmentProfileId; }
        public void setRunnerEnvironmentProfileId(String value) {
            this.runnerEnvironmentProfileId = value == null ? "" : value;
        }
        public String getFixtureProfileId() { return fixtureProfileId; }
        public void setFixtureProfileId(String value) {
            this.fixtureProfileId = value == null ? "" : value;
        }
        public String getSourceProfileId() { return sourceProfileId; }
        public void setSourceProfileId(String value) {
            this.sourceProfileId = value == null ? "" : value;
        }
        public Instant getExpiresAt() { return expiresAt; }
        public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
        public Set<ScenarioKind> getAllowedScenarioKinds() { return allowedScenarioKinds; }
        public void setAllowedScenarioKinds(Set<ScenarioKind> value) {
            this.allowedScenarioKinds = value == null ? new LinkedHashSet<>() : new LinkedHashSet<>(value);
        }
        public Set<String> getPersonaArtifactHashes() { return personaArtifactHashes; }
        public void setPersonaArtifactHashes(Set<String> value) {
            this.personaArtifactHashes = value == null ? new LinkedHashSet<>() : new LinkedHashSet<>(value);
        }
        public Set<String> getTargetResourceArtifactHashes() { return targetResourceArtifactHashes; }
        public void setTargetResourceArtifactHashes(Set<String> value) {
            this.targetResourceArtifactHashes = value == null ? new LinkedHashSet<>() : new LinkedHashSet<>(value);
        }
    }
}
