package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_GOLDEN_CURATE;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;

@Service
public final class PushGoldenAiAuthorityService {

    private static final Set<String> ROLES = Set.of(
        "CURATOR", "REVIEWER_A", "REVIEWER_B", "ADJUDICATOR", "QA_LEAD"
    );
    private static final Pattern SHA256 = Pattern.compile("^[0-9a-f]{64}$");

    public record PrincipalProfile(
        String role,
        String provider,
        String model,
        String agentProfileHash,
        String instructionText
    ) {
    }

    public record Configuration(
        PushGoldenAiAuthorityPort.ConfiguredAuthority authority,
        PushGoldenDatasetPort.FrozenRegistry registry
    ) {
    }

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushGoldenDatasetPort datasets;
    private final PushGoldenAiAuthorityPort authorities;
    private final ObjectMapper mapper;
    private final PushEvaluatorQualityCanonicalizer canonicalizer;
    private final Clock clock;

    @Autowired
    public PushGoldenAiAuthorityService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushGoldenDatasetPort datasets,
        PushGoldenAiAuthorityPort authorities,
        ObjectMapper mapper
    ) {
        this(
            projects, permissions, datasets, authorities, mapper,
            Clock.systemUTC()
        );
    }

    PushGoldenAiAuthorityService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushGoldenDatasetPort datasets,
        PushGoldenAiAuthorityPort authorities,
        ObjectMapper mapper,
        Clock clock
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.datasets = Objects.requireNonNull(datasets, "datasets");
        this.authorities = Objects.requireNonNull(authorities, "authorities");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.canonicalizer = new PushEvaluatorQualityCanonicalizer(mapper);
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<Configuration> configureAndFreeze(
        UUID projectId,
        UUID goldenDatasetId,
        long expectedRevision,
        boolean machineReviewConfirmed,
        String rationale,
        List<PrincipalProfile> profiles,
        String idempotencyKey,
        UUID correlationId
    ) {
        requireScope(goldenDatasetId, expectedRevision);
        if (!machineReviewConfirmed) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_AI_AUTHORITY_CONFIRMATION_REQUIRED"
            );
        }
        String normalizedRationale = required(
            rationale, "GOLDEN_AI_AUTHORITY_RATIONALE_INVALID", 500
        );
        if (normalizedRationale.length() < 10) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_AI_AUTHORITY_RATIONALE_INVALID"
            );
        }
        List<PrincipalProfile> validated = validateProfiles(profiles);
        String key = idempotencyKey(idempotencyKey);
        UUID operationCorrelationId = correlationId == null
            ? UUID.randomUUID() : correlationId;
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(
                PUSH_QUALITY_GOLDEN_CURATE
            ).thenReturn(identity))
            .flatMap(identity -> datasets.find(projectId, goldenDatasetId)
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    NOT_FOUND, "GOLDEN_DATASET_NOT_FOUND"
                )))
                .flatMap(dataset -> configure(
                    identity, dataset, expectedRevision,
                    normalizedRationale, validated, key,
                    operationCorrelationId
                )));
    }

    private Mono<Configuration> configure(
        PushActor identity,
        PushGoldenDatasetPort.DatasetSummary dataset,
        long expectedRevision,
        String rationale,
        List<PrincipalProfile> profiles,
        String idempotencyKey,
        UUID correlationId
    ) {
        if (!("DRAFT".equals(dataset.status())
            || "REGISTRY_FROZEN".equals(dataset.status()))
            || dataset.aggregateRevision() < expectedRevision) {
            return Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_AI_AUTHORITY_DATASET_NOT_CONFIGURABLE"
            ));
        }
        List<PushGoldenAiAuthorityPort.Principal> principals = profiles.stream()
            .map(profile -> principal(dataset.projectId(), profile))
            .sorted(Comparator.comparing(
                PushGoldenAiAuthorityPort.Principal::workflowRole
            ))
            .toList();
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("schemaVersion", "push-quality-golden-ai-authority-v1");
        manifest.put("goldenDatasetId", dataset.id());
        manifest.put("evaluatorCode", dataset.evaluatorCode());
        manifest.put("authorityModel", "AI_OPERATED");
        manifest.put("assuranceModel", "INDEPENDENT_CONTROL");
        manifest.put("attestationStrength", "DECLARED");
        manifest.put("principals", principals.stream().map(value -> Map.of(
            "grantId", value.principalGrantId().toString(),
            "principalUserId", value.principalUserId().toString(),
            "role", value.workflowRole(),
            "provider", value.provider(),
            "model", value.model(),
            "agentProfileHash", value.agentProfileHash(),
            "instructionHash", value.instructionHash()
        )).toList());
        JsonNode authorityManifest = mapper.valueToTree(manifest);
        String authorityHash = canonicalizer.sha256(authorityManifest);
        String keyHash = PushEvaluatorQualityPolicyService.sha256Text(
            idempotencyKey
        );
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("schemaVersion",
            "push-quality-golden-ai-authority-command-v1");
        request.put("goldenDatasetId", dataset.id());
        request.put("expectedRevision", expectedRevision);
        request.put("authorityManifestHash", authorityHash);
        request.put("rationale", rationale);
        request.put("idempotencyKeyHash", keyHash);
        String fingerprint = canonicalizer.sha256(request);
        Instant now = clock.instant();
        var command = new PushGoldenAiAuthorityPort.ConfigureAuthority(
            PushStableIds.forFact(
                dataset.id(), "golden-dataset-event",
                "AI_AUTHORITY_CONFIGURED:" + fingerprint
            ),
            dataset.projectId(), dataset.id(), expectedRevision,
            authorityManifest, authorityHash, principals,
            profiles.stream().collect(java.util.stream.Collectors.toMap(
                profile -> principal(dataset.projectId(), profile).principalGrantId(), PrincipalProfile::instructionText)), rationale,
            actor(identity), actorUserId(identity), fingerprint, keyHash,
            correlationId, now
        );
        return authorities.configure(command)
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT,
                "GOLDEN_AI_AUTHORITY_CONFLICT_OR_IDEMPOTENCY_MISMATCH"
            )))
            .flatMap(configured -> freeze(
                identity, dataset, configured, rationale,
                idempotencyKey, correlationId, now
            ));
    }

    private Mono<Configuration> freeze(
        PushActor identity,
        PushGoldenDatasetPort.DatasetSummary dataset,
        PushGoldenAiAuthorityPort.ConfiguredAuthority configured,
        String rationale,
        String idempotencyKey,
        UUID correlationId,
        Instant occurredAt
    ) {
        List<PushGoldenDatasetPort.ParticipantAssignment> participants =
            configured.principals().stream()
                .map(principal -> new PushGoldenDatasetPort
                    .ParticipantAssignment(
                    PushStableIds.forFact(
                        dataset.id(), "golden-dataset-participant",
                        principal.workflowRole() + ":"
                            + principal.principalUserId()
                    ),
                    null, principal.principalUserId(),
                    principal.workflowRole(), rationale,
                    "AI_AGENT", principal.principalGrantId()
                ))
                .sorted(Comparator.comparing(
                    PushGoldenDatasetPort.ParticipantAssignment::role
                ))
                .toList();
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("schemaVersion",
            "push-quality-golden-dataset-registry-v2");
        snapshot.put("projectId", dataset.projectId());
        snapshot.put("programId", dataset.programId());
        snapshot.put("goldenDatasetId", dataset.id());
        snapshot.put("evaluatorCode", dataset.evaluatorCode());
        snapshot.put("anchorEvaluatorVersionId",
            dataset.anchorEvaluatorVersionId());
        snapshot.put("anchorEvaluatorVersion",
            dataset.anchorEvaluatorVersionNumber());
        snapshot.put("authorityModel", configured.authorityModel());
        snapshot.put("authorityManifestHash",
            configured.authorityManifestHash());
        snapshot.put("expectedRevision", configured.aggregateRevision());
        snapshot.put("participants", participants.stream().map(value -> Map.of(
            "principalType", value.principalType(),
            "principalUserId", value.userId(),
            "principalGrantId", value.aiPrincipalGrantId(),
            "role", value.role()
        )).toList());
        JsonNode registry = mapper.valueToTree(snapshot);
        String fingerprint = canonicalizer.sha256(registry);
        String freezeKey = idempotencyKey + ":registry";
        PushGoldenAiAuthorityPort.Principal curator = configured.principals()
            .stream()
            .filter(value -> "CURATOR".equals(value.workflowRole()))
            .findFirst()
            .orElseThrow(() -> new PushQualityFailure(
                CONFLICT, "GOLDEN_AI_CURATOR_PRINCIPAL_REQUIRED"
            ));
        PushGoldenAiExecution execution = new PushGoldenAiExecution(
            PushStableIds.forFact(
                dataset.id(), "golden-ai-execution-receipt",
                "FREEZE_REGISTRY:" + fingerprint
            ),
            curator.principalGrantId(), correlationId.toString(),
            configured.authorityManifestHash(), "DECLARED"
        );
        return datasets.freezeRegistry(new PushGoldenDatasetPort.FreezeRegistry(
                PushStableIds.forFact(
                    dataset.id(), "golden-dataset-event",
                    "REGISTRY_FROZEN:" + fingerprint
                ),
                dataset.projectId(), dataset.id(),
                configured.aggregateRevision(), participants, registry,
                fingerprint,
                PushEvaluatorQualityPolicyService.sha256Text(freezeKey),
                actor(identity), actorUserId(identity), correlationId,
                occurredAt, execution
            ))
            .map(frozen -> new Configuration(configured, frozen))
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT,
                "GOLDEN_AI_REGISTRY_CONFLICT_OR_IDEMPOTENCY_MISMATCH"
            )));
    }

    private static PushGoldenAiAuthorityPort.Principal principal(
        UUID projectId,
        PrincipalProfile value
    ) {
        return new PushGoldenAiAuthorityPort.Principal(
            PushStableIds.forFact(
                projectId, "golden-ai-principal", value.role()
            ),
            PushStableIds.forFact(
                projectId, "golden-ai-principal-grant", value.role()
            ),
            value.role(), value.provider(), value.model(),
            value.agentProfileHash(), PushEvaluatorQualityPolicyService.sha256Text(value.instructionText())
        );
    }

    private static List<PrincipalProfile> validateProfiles(
        List<PrincipalProfile> values
    ) {
        List<PrincipalProfile> profiles = List.copyOf(
            values == null ? List.of() : values
        ).stream().map(value -> {
            if (value == null) {
                throw new PushQualityFailure(
                    BAD_REQUEST, "GOLDEN_AI_PRINCIPAL_ROSTER_INVALID"
                );
            }
            return new PrincipalProfile(
                upper(value.role()),
                required(value.provider(),
                    "GOLDEN_AI_PROVIDER_INVALID", 120),
                required(value.model(), "GOLDEN_AI_MODEL_INVALID", 160),
                hash(value.agentProfileHash()), instruction(value.instructionText())
            );
        }).toList();
        if (profiles.size() != ROLES.size()
            || profiles.stream().map(PrincipalProfile::role).distinct()
            .count() != ROLES.size()
            || !profiles.stream().map(PrincipalProfile::role)
            .collect(java.util.stream.Collectors.toSet()).equals(ROLES)
            || profiles.stream().map(PrincipalProfile::agentProfileHash)
            .distinct().count() != ROLES.size()) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_AI_PRINCIPAL_ROSTER_INVALID"
            );
        }
        return profiles.stream()
            .sorted(Comparator.comparing(PrincipalProfile::role))
            .toList();
    }

    private static String hash(String value) {
        String normalized = value == null ? "" : value.trim();
        if (!SHA256.matcher(normalized).matches()) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_AI_PROVENANCE_HASH_INVALID"
            );
        }
        return normalized;
    }

    private static String instruction(String value) {
        if (value == null || value.isBlank() || value.length() > 32768 || value.indexOf('\0') >= 0) {
            throw new PushQualityFailure(BAD_REQUEST, "GOLDEN_AI_INSTRUCTION_TEXT_INVALID");
        }
        for (int i = 0; i < value.length(); i++) {
            char current = value.charAt(i);
            if (Character.isHighSurrogate(current)) {
                if (++i >= value.length() || !Character.isLowSurrogate(value.charAt(i)))
                    throw new PushQualityFailure(BAD_REQUEST, "GOLDEN_AI_INSTRUCTION_TEXT_INVALID");
            } else if (Character.isLowSurrogate(current)) {
                throw new PushQualityFailure(BAD_REQUEST, "GOLDEN_AI_INSTRUCTION_TEXT_INVALID");
            }
        }
        // Do not trim or normalize line endings: the authority hash commits to exact UTF-8 text.
        return value;
    }

    private static String upper(String value) {
        String normalized = value == null ? ""
            : value.trim().toUpperCase(Locale.ROOT);
        if (!ROLES.contains(normalized)) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_AI_PRINCIPAL_ROLE_INVALID"
            );
        }
        return normalized;
    }

    private static String required(String value, String code, int limit) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.isEmpty() || normalized.length() > limit) {
            throw new PushQualityFailure(BAD_REQUEST, code);
        }
        return normalized;
    }

    private static String idempotencyKey(String value) {
        String key = value == null ? "" : value.trim();
        if (key.length() < 16 || key.length() > 96) {
            throw new PushQualityFailure(
                BAD_REQUEST,
                "IDEMPOTENCY_KEY_MUST_HAVE_16_TO_96_CHARACTERS"
            );
        }
        return key;
    }

    private static void requireScope(UUID datasetId, long revision) {
        if (datasetId == null || revision < 1) {
            throw new PushQualityFailure(
                BAD_REQUEST, "GOLDEN_AI_AUTHORITY_SCOPE_INVALID"
            );
        }
    }

    private static String actor(PushActor identity) {
        if (identity == null || !identity.trustedForWorkflow()) {
            throw new PushQualityFailure(
                UNAUTHORIZED, "TRUSTED_GOLDEN_INITIATOR_REQUIRED"
            );
        }
        String actor = identity.userId() == null
            ? identity.username().orElse(null) : identity.userId();
        if (actor == null || actor.isBlank()) {
            throw new PushQualityFailure(
                UNAUTHORIZED, "TRUSTED_GOLDEN_INITIATOR_REQUIRED"
            );
        }
        return actor.trim();
    }

    private static UUID actorUserId(PushActor identity) {
        try {
            return UUID.fromString(actor(identity));
        } catch (IllegalArgumentException invalid) {
            throw new PushQualityFailure(
                UNAUTHORIZED, "LOCAL_INITIATOR_USER_ID_REQUIRED"
            );
        }
    }
}
