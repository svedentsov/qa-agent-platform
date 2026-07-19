package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;

/** Validates and resolves server-owned runner profiles without exposing their secrets. */
@Component
public final class J5SecurityServerProfileCatalog {

    private static final java.util.regex.Pattern SHA256 =
        java.util.regex.Pattern.compile("[0-9a-f]{64}");
    private static final java.util.regex.Pattern PROFILE =
        java.util.regex.Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,159}");

    private final J5SecuritySandboxProperties properties;

    public J5SecurityServerProfileCatalog(J5SecuritySandboxProperties properties) {
        this.properties = Objects.requireNonNull(properties, "properties");
    }

    public ResolvedProfile resolve(
        String allowedEnvironmentArtifactHash,
        DataScope scope,
        SecurityTestPlan plan,
        Instant now
    ) {
        if (!properties.isEnabled()) {
            throw new IllegalStateException("J5_SECURITY_SANDBOX_DISABLED");
        }
        List<J5SecuritySandboxProperties.EnvironmentProfile> matching = properties.getEnvironments()
            .stream().filter(item -> allowedEnvironmentArtifactHash.equals(
                    item.getAllowedEnvironmentArtifactHash())
                || J5SecurityContextProfileCatalog.matchesArtifactHash(
                    item, scope, allowedEnvironmentArtifactHash)).toList();
        if (matching.size() != 1) {
            throw new IllegalStateException("J5_ALLOWED_ENVIRONMENT_PROFILE_NOT_EXACT");
        }
        J5SecuritySandboxProperties.EnvironmentProfile configured = matching.getFirst();
        requireHash(configured.getScopeHash(), "J5_ENVIRONMENT_SCOPE_HASH_INVALID");
        requireHash(configured.getTargetBaseUrlHash(), "J5_TARGET_BASE_URL_HASH_INVALID");
        requireHash(configured.getCredentialProfileHash(), "J5_CREDENTIAL_PROFILE_HASH_INVALID");
        requireProfile(configured.getEnvironmentId(), "J5_ENVIRONMENT_ID_INVALID");
        requireProfile(configured.getRunnerEnvironmentProfileId(),
            "J5_RUNNER_ENVIRONMENT_PROFILE_INVALID");
        requireProfile(configured.getFixtureProfileId(), "J5_FIXTURE_PROFILE_INVALID");
        requireProfile(configured.getSourceProfileId(), "J5_SOURCE_PROFILE_INVALID");
        if (!configured.getScopeHash().equals(scope.scopeHash())) {
            throw new SecurityException("J5_ALLOWED_ENVIRONMENT_SCOPE_MISMATCH");
        }
        if (configured.getEnvironmentClass() == null || configured.getExpiresAt() == null
            || !configured.getExpiresAt().isAfter(now)) {
            throw new IllegalStateException("J5_ALLOWED_ENVIRONMENT_EXPIRED_OR_INCOMPLETE");
        }
        Set<ScenarioKind> plannedKinds = new HashSet<>(plan.scenarios().stream()
            .map(SecurityScenario::kind).toList());
        if (!configured.getAllowedScenarioKinds().containsAll(plannedKinds)) {
            throw new SecurityException("J5_ENVIRONMENT_SCENARIO_KIND_NOT_ALLOWED");
        }
        Set<String> requiredPersonas = new HashSet<>(plan.scenarios().stream()
            .map(SecurityScenario::personaArtifactHash).filter(value -> !value.isBlank()).toList());
        Set<String> requiredTargets = new HashSet<>(plan.scenarios().stream()
            .map(SecurityScenario::targetResourceArtifactHash).filter(value -> !value.isBlank()).toList());
        requireConfiguredHashes(configured.getPersonaArtifactHashes(),
            "J5_PERSONA_FIXTURE_HASH_INVALID");
        requireConfiguredHashes(configured.getTargetResourceArtifactHashes(),
            "J5_RESOURCE_FIXTURE_HASH_INVALID");
        if (!configured.getPersonaArtifactHashes().containsAll(requiredPersonas)) {
            throw new IllegalStateException("J5_PERSONA_FIXTURES_MISSING");
        }
        if (!configured.getTargetResourceArtifactHashes().containsAll(requiredTargets)) {
            throw new IllegalStateException("J5_RESOURCE_FIXTURES_MISSING");
        }
        SecurityEnvironment draft = new SecurityEnvironment(
            scope.scopeHash(), configured.getEnvironmentId(), configured.getEnvironmentClass(),
            configured.getTargetBaseUrlHash(), Set.copyOf(configured.getAllowedScenarioKinds()),
            profileBindingHash(configured), configured.getExpiresAt(), NO_HASH);
        SecurityEnvironment environment = new SecurityEnvironment(
            draft.scopeHash(), draft.environmentId(), draft.environmentClass(), draft.baseUrlHash(),
            draft.allowedScenarioKinds(), draft.credentialProfileHash(), draft.expiresAt(),
            SecurityJourneyHashing.environmentHash(draft));
        return new ResolvedProfile(environment, configured.getRunnerEnvironmentProfileId(),
            configured.getFixtureProfileId(), configured.getSourceProfileId());
    }

    /** Lookup used after the exact environment has already been validated and stored. */
    public ResolvedProfile exactStored(
        SecurityEnvironment environment,
        SecurityTestPlan plan,
        Instant now
    ) {
        if (!properties.isEnabled()) {
            throw new IllegalStateException("J5_SECURITY_SANDBOX_DISABLED");
        }
        List<J5SecuritySandboxProperties.EnvironmentProfile> matching = properties.getEnvironments()
            .stream().filter(item -> item.getEnvironmentId().equals(environment.environmentId()))
            .filter(item -> item.getScopeHash().equals(environment.scopeHash()))
            .toList();
        if (matching.size() != 1) {
            throw new IllegalStateException("J5_STORED_ENVIRONMENT_PROFILE_NOT_EXACT");
        }
        var configured = matching.getFirst();
        requireHash(configured.getTargetBaseUrlHash(), "J5_TARGET_BASE_URL_HASH_INVALID");
        requireHash(configured.getCredentialProfileHash(), "J5_CREDENTIAL_PROFILE_HASH_INVALID");
        if (configured.getEnvironmentClass() == null || configured.getExpiresAt() == null
            || !configured.getExpiresAt().isAfter(now)) {
            throw new IllegalStateException("J5_STORED_ENVIRONMENT_EXPIRED_OR_INCOMPLETE");
        }
        Set<String> personas = new HashSet<>(plan.scenarios().stream()
            .map(SecurityScenario::personaArtifactHash).filter(value -> !value.isBlank()).toList());
        Set<String> targets = new HashSet<>(plan.scenarios().stream()
            .map(SecurityScenario::targetResourceArtifactHash).filter(value -> !value.isBlank()).toList());
        requireConfiguredHashes(configured.getPersonaArtifactHashes(),
            "J5_PERSONA_FIXTURE_HASH_INVALID");
        requireConfiguredHashes(configured.getTargetResourceArtifactHashes(),
            "J5_RESOURCE_FIXTURE_HASH_INVALID");
        if (!configured.getPersonaArtifactHashes().containsAll(personas)
            || !configured.getTargetResourceArtifactHashes().containsAll(targets)) {
            throw new SecurityException("J5_STORED_FIXTURE_PROFILE_CHANGED");
        }
        SecurityEnvironment draft = new SecurityEnvironment(
            configured.getScopeHash(), configured.getEnvironmentId(),
            configured.getEnvironmentClass(), configured.getTargetBaseUrlHash(),
            Set.copyOf(configured.getAllowedScenarioKinds()), profileBindingHash(configured),
            configured.getExpiresAt(), NO_HASH);
        SecurityEnvironment recomputed = new SecurityEnvironment(
            draft.scopeHash(), draft.environmentId(), draft.environmentClass(), draft.baseUrlHash(),
            draft.allowedScenarioKinds(), draft.credentialProfileHash(), draft.expiresAt(),
            SecurityJourneyHashing.environmentHash(draft));
        if (!recomputed.equals(environment)) {
            throw new SecurityException("J5_STORED_ENVIRONMENT_PROFILE_CHANGED");
        }
        requireProfile(configured.getRunnerEnvironmentProfileId(),
            "J5_RUNNER_ENVIRONMENT_PROFILE_INVALID");
        requireProfile(configured.getFixtureProfileId(), "J5_FIXTURE_PROFILE_INVALID");
        requireProfile(configured.getSourceProfileId(), "J5_SOURCE_PROFILE_INVALID");
        return new ResolvedProfile(recomputed, configured.getRunnerEnvironmentProfileId(),
            configured.getFixtureProfileId(), configured.getSourceProfileId());
    }

    public RunnerConnection runnerConnection() {
        if (!properties.isEnabled()) {
            throw new IllegalStateException("J5_SECURITY_SANDBOX_DISABLED");
        }
        URI uri = Objects.requireNonNull(properties.getRunnerBaseUri(),
            "J5_RUNNER_BASE_URI_MISSING");
        boolean secure = "https".equalsIgnoreCase(uri.getScheme());
        boolean loopbackHttp = "http".equalsIgnoreCase(uri.getScheme())
            && properties.isAllowLoopbackHttp() && loopback(uri.getHost());
        if ((!secure && !loopbackHttp) || uri.getUserInfo() != null || uri.getQuery() != null
            || uri.getFragment() != null || uri.getHost() == null
            || (uri.getPath() != null && !uri.getPath().isBlank() && !"/".equals(uri.getPath()))) {
            throw new SecurityException("J5_RUNNER_ORIGIN_NOT_ALLOWED");
        }
        String token = secret(properties.getRunnerAuthorizationToken(),
            "J5_RUNNER_AUTHORIZATION_SECRET_MISSING");
        String hmac = secret(properties.getOfficialHmacSecret(),
            "J5_RUNNER_HMAC_SECRET_MISSING");
        requireProfile(properties.getRunnerProvider(), "J5_RUNNER_PROVIDER_INVALID");
        requireProfile(properties.getRunnerProject(), "J5_RUNNER_PROJECT_INVALID");
        Duration timeout = properties.getRequestTimeout();
        if (timeout == null || timeout.isZero() || timeout.isNegative()
            || timeout.compareTo(Duration.ofMinutes(30)) > 0) {
            throw new IllegalStateException("J5_RUNNER_TIMEOUT_INVALID");
        }
        return new RunnerConnection(uri, token, hmac, properties.getRunnerProvider(),
            properties.getRunnerProject(), timeout);
    }

    public RunnerIdentity runnerIdentity() {
        RunnerConnection connection = runnerConnection();
        String normalized = connection.baseUri().getScheme().toLowerCase(java.util.Locale.ROOT)
            + "://" + connection.baseUri().getHost().toLowerCase(java.util.Locale.ROOT)
            + ":" + effectivePort(connection.baseUri());
        return new RunnerIdentity(sha256(normalized), connection.provider(), connection.project());
    }

    private static boolean loopback(String host) {
        try {
            return host != null && InetAddress.getByName(host).isLoopbackAddress();
        } catch (Exception ignored) {
            return false;
        }
    }

    private static void requireConfiguredHashes(Set<String> values, String code) {
        if (values == null || values.stream().anyMatch(value -> !SHA256.matcher(value).matches())) {
            throw new IllegalStateException(code);
        }
    }

    private static void requireHash(String value, String code) {
        if (value == null || !SHA256.matcher(value).matches()) {
            throw new IllegalStateException(code);
        }
    }

    private static void requireProfile(String value, String code) {
        if (value == null || !PROFILE.matcher(value).matches()) {
            throw new IllegalStateException(code);
        }
    }

    private static String secret(String value, String code) {
        String result = value == null ? "" : value.strip();
        if (result.length() < 32 || result.length() > 4096 || result.indexOf('\0') >= 0) {
            throw new IllegalStateException(code);
        }
        return result;
    }

    static String profileBindingHash(
        J5SecuritySandboxProperties.EnvironmentProfile profile
    ) {
        try {
            String canonical = String.join("\n",
                "j5-server-profile-binding-v1",
                profile.getAllowedEnvironmentArtifactHash(), profile.getScopeHash(),
                profile.getEnvironmentId(), profile.getEnvironmentClass().name(),
                profile.getTargetBaseUrlHash(), profile.getCredentialProfileHash(),
                profile.getRunnerEnvironmentProfileId(), profile.getFixtureProfileId(),
                profile.getSourceProfileId(), profile.getContextProfileId(),
                profile.getContextProfileLabel(),
                Boolean.toString(profile.isAllowInlineContext()),
                Objects.toString(profile.getContextValidFrom(), ""),
                profile.getExpiresAt().toString(),
                profile.getAllowedScenarioKinds().stream().map(Enum::name).sorted()
                    .reduce((left, right) -> left + "," + right).orElse(""),
                profile.getPersonaArtifactHashes().stream().sorted()
                    .reduce((left, right) -> left + "," + right).orElse(""),
                profile.getTargetResourceArtifactHashes().stream().sorted()
                    .reduce((left, right) -> left + "," + right).orElse(""));
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("J5_SERVER_PROFILE_HASH_FAILED", error);
        }
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("J5_SERVER_HASH_FAILED", error);
        }
    }

    private static int effectivePort(URI uri) {
        if (uri.getPort() >= 0) return uri.getPort();
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    public record ResolvedProfile(
        SecurityEnvironment environment,
        String runnerEnvironmentProfileId,
        String fixtureProfileId,
        String sourceProfileId
    ) {
        public ResolvedProfile {
            Objects.requireNonNull(environment, "environment");
            requireProfile(runnerEnvironmentProfileId, "J5_RUNNER_ENVIRONMENT_PROFILE_INVALID");
            requireProfile(fixtureProfileId, "J5_FIXTURE_PROFILE_INVALID");
            requireProfile(sourceProfileId, "J5_SOURCE_PROFILE_INVALID");
        }
    }

    public record RunnerConnection(
        URI baseUri,
        String authorizationToken,
        String officialHmacSecret,
        String provider,
        String project,
        Duration timeout
    ) { }

    public record RunnerIdentity(String originHash, String provider, String project) {
        public RunnerIdentity {
            requireHash(originHash, "J5_RUNNER_ORIGIN_HASH_INVALID");
            requireProfile(provider, "J5_RUNNER_PROVIDER_INVALID");
            requireProfile(project, "J5_RUNNER_PROJECT_INVALID");
        }
    }
}
