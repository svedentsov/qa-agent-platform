package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.AllowedEnvironmentContext;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.ALLOWED_ENVIRONMENT_VERSION;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.DataScope;

/**
 * Resolves the safe selector shown by the J5 context API to one complete server-owned
 * sandbox profile. Runner coordinates, credentials and fixture hashes never leave it.
 */
@Component
public final class J5SecurityContextProfileCatalog {

    private static final Pattern PROFILE =
            Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{1,79}");
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    private static final String GENERIC_ENVIRONMENT_CLASS = "J5_API_SECURITY_ISOLATED";
    private static final Set<String> ALLOWED_DATA_CLASSES = Set.of("API_SECURITY");
    private static final ObjectMapper CANONICAL_MAPPER =
            new ObjectMapper().findAndRegisterModules()
                    .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
                    .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                    .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    private final J5SecuritySandboxProperties properties;
    private final J5SecurityServerProfileCatalog executionProfiles;
    private final ObjectMapper mapper;

    public J5SecurityContextProfileCatalog(
            J5SecuritySandboxProperties properties,
            J5SecurityServerProfileCatalog executionProfiles,
            ObjectMapper objectMapper
    ) {
        this.properties = Objects.requireNonNull(properties, "properties");
        this.executionProfiles = Objects.requireNonNull(executionProfiles, "executionProfiles");
        ObjectMapper source = objectMapper == null
                ? new ObjectMapper().findAndRegisterModules() : objectMapper;
        this.mapper = source.copy().findAndRegisterModules()
                .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    public List<ProfileView> available(DataScope scope, UUID projectId, Instant now) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(now, "now");
        if (!properties.isEnabled()) return List.of();
        try {
            executionProfiles.runnerConnection();
            return properties.getEnvironments().stream()
                    .filter(profile -> readyForScope(profile, scope, projectId, now))
                    .map(this::view)
                    .sorted(Comparator.comparing(ProfileView::label)
                            .thenComparing(ProfileView::profileId))
                    .toList();
        } catch (RuntimeException unavailable) {
            return List.of();
        }
    }

    public PreparedProfile resolve(
            String profileId,
            DataScope scope,
            UUID projectId,
            Instant now,
            boolean inlineInput
    ) {
        String selector = selector(profileId);
        executionProfiles.runnerConnection();
        List<J5SecuritySandboxProperties.EnvironmentProfile> matches =
                properties.getEnvironments().stream()
                        .filter(profile -> selector.equals(profile.getContextProfileId()))
                        .filter(profile -> readyForScope(profile, scope, projectId, now))
                        .toList();
        if (matches.size() != 1) {
            throw new IllegalStateException("J5_CONTEXT_PROFILE_NOT_EXACT_OR_UNAVAILABLE");
        }
        var profile = matches.getFirst();
        if (inlineInput && !profile.isAllowInlineContext()) {
            throw new SecurityException("J5_CONTEXT_INLINE_INPUT_NOT_ALLOWED");
        }
        AllowedEnvironmentContext context = environmentContext(profile, scope, projectId);
        String payload = json(context);
        String hash = sha256(payload);
        return new PreparedProfile(view(profile), payload, hash);
    }

    /** Used by the execution boundary to accept only the exact server-generated context. */
    static boolean matchesArtifactHash(
            J5SecuritySandboxProperties.EnvironmentProfile profile,
            DataScope scope,
            String artifactHash
    ) {
        if (profile == null || scope == null || artifactHash == null) return false;
        if (artifactHash.equals(profile.getAllowedEnvironmentArtifactHash())) return true;
        try {
            UUID projectId = UUID.fromString(scope.projectId());
            String payload = canonicalJson(environmentContext(profile, scope, projectId));
            return MessageDigest.isEqual(
                    artifactHash.getBytes(StandardCharsets.US_ASCII),
                    sha256(payload).getBytes(StandardCharsets.US_ASCII));
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    private boolean readyForScope(
            J5SecuritySandboxProperties.EnvironmentProfile profile,
            DataScope scope,
            UUID projectId,
            Instant now
    ) {
        try {
            selector(profile.getContextProfileId());
            label(profile.getContextProfileLabel());
            requireHash(profile.getScopeHash(), "J5_CONTEXT_PROFILE_SCOPE_HASH_INVALID");
            requireHash(profile.getTargetBaseUrlHash(), "J5_CONTEXT_TARGET_HASH_INVALID");
            requireHash(profile.getCredentialProfileHash(), "J5_CONTEXT_CREDENTIAL_HASH_INVALID");
            requireProfile(profile.getEnvironmentId(), "J5_CONTEXT_ENVIRONMENT_ID_INVALID");
            requireProfile(profile.getRunnerEnvironmentProfileId(),
                    "J5_CONTEXT_RUNNER_PROFILE_INVALID");
            requireProfile(profile.getFixtureProfileId(), "J5_CONTEXT_FIXTURE_PROFILE_INVALID");
            requireProfile(profile.getSourceProfileId(), "J5_CONTEXT_SOURCE_PROFILE_INVALID");
            requireHashes(profile.getPersonaArtifactHashes(),
                    "J5_CONTEXT_PERSONA_FIXTURES_MISSING");
            requireHashes(profile.getTargetResourceArtifactHashes(),
                    "J5_CONTEXT_RESOURCE_FIXTURES_MISSING");
            Instant validFrom = Objects.requireNonNull(profile.getContextValidFrom(),
                    "J5_CONTEXT_PROFILE_VALID_FROM_MISSING");
            Instant expiresAt = Objects.requireNonNull(profile.getExpiresAt(),
                    "J5_CONTEXT_PROFILE_EXPIRES_AT_MISSING");
            return profile.getEnvironmentClass() != null
                    && !profile.getAllowedScenarioKinds().isEmpty()
                    && profile.getScopeHash().equals(scope.scopeHash())
                    && projectId.toString().equals(scope.projectId())
                    && !now.isBefore(validFrom) && now.isBefore(expiresAt);
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    private static AllowedEnvironmentContext environmentContext(
            J5SecuritySandboxProperties.EnvironmentProfile profile,
            DataScope scope,
            UUID projectId
    ) {
        String bindingHash = J5SecurityServerProfileCatalog.profileBindingHash(profile);
        String receiptDigest = sha256(String.join("\n",
                "j5-context-environment-receipt-v1",
                scope.scopeHash(), profile.getContextProfileId(), bindingHash,
                profile.getContextValidFrom().toString(), profile.getExpiresAt().toString()));
        return new AllowedEnvironmentContext(
                ALLOWED_ENVIRONMENT_VERSION,
                profile.getContextProfileId(),
                GENERIC_ENVIRONMENT_CLASS,
                projectId,
                ALLOWED_DATA_CLASSES,
                bindingHash,
                profile.getContextValidFrom(),
                profile.getExpiresAt(),
                receiptDigest);
    }

    private ProfileView view(J5SecuritySandboxProperties.EnvironmentProfile profile) {
        return new ProfileView(selector(profile.getContextProfileId()),
                label(profile.getContextProfileLabel()), profile.isAllowInlineContext());
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("J5_CONTEXT_PROFILE_ENCODING_FAILED", error);
        }
    }

    private static String canonicalJson(Object value) {
        try {
            return CANONICAL_MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("J5_CONTEXT_PROFILE_ENCODING_FAILED", error);
        }
    }

    private static String selector(String value) {
        String result = value == null ? "" : value.strip();
        if (!PROFILE.matcher(result).matches()) {
            throw new IllegalStateException("J5_CONTEXT_PROFILE_ID_INVALID");
        }
        return result;
    }

    private static String label(String value) {
        String result = value == null ? "" : value.strip();
        String lower = result.toLowerCase(Locale.ROOT);
        if (result.isEmpty() || result.length() > 160 || result.indexOf('\0') >= 0
                || result.chars().anyMatch(Character::isISOControl)
                || lower.contains("://") || lower.contains("password")
                || lower.contains("secret") || lower.contains("token")
                || lower.contains("api key") || lower.contains("api-key")) {
            throw new IllegalStateException("J5_CONTEXT_PROFILE_LABEL_INVALID");
        }
        return result;
    }

    private static void requireProfile(String value, String code) {
        if (value == null || !PROFILE.matcher(value).matches()) {
            throw new IllegalStateException(code);
        }
    }

    private static void requireHash(String value, String code) {
        if (value == null || !SHA256.matcher(value).matches()) {
            throw new IllegalStateException(code);
        }
    }

    private static void requireHashes(Set<String> values, String code) {
        if (values == null || values.isEmpty()
                || values.stream().anyMatch(value -> value == null
                || !SHA256.matcher(value).matches())) {
            throw new IllegalStateException(code);
        }
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("J5_CONTEXT_HASH_FAILED", error);
        }
    }

    public record ProfileView(String profileId, String label, boolean inlineInputAllowed) {
        public ProfileView {
            profileId = selector(profileId);
            label = J5SecurityContextProfileCatalog.label(label);
        }
    }

    public record PreparedProfile(ProfileView view, String environmentPayload,
                                  String environmentHash) {
        public PreparedProfile {
            Objects.requireNonNull(view, "view");
            environmentPayload = Objects.requireNonNull(environmentPayload,
                    "environmentPayload");
            requireHash(environmentHash, "J5_CONTEXT_ENVIRONMENT_HASH_INVALID");
        }
    }
}
