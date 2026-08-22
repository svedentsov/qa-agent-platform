package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityReadModels.Capabilities;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_ADJUDICATE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_ANNOTATE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_POLICY_MANAGE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATOR_APPROVE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATOR_APPROVE_OVERRIDE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_GOLDEN_CURATE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_ORACLE_READ;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.SERVICE_UNAVAILABLE;

/**
 * One server-authoritative capability calculation shared by every evaluator
 * quality response. UI code must never infer these values from a role name.
 */
@Service
public final class PushEvaluatorQualityCapabilitiesService {

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushEvaluatorQualityFeatureProperties features;

    public PushEvaluatorQualityCapabilitiesService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushEvaluatorQualityFeatureProperties features
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.features = Objects.requireNonNull(features, "features");
    }

    public Mono<Capabilities> capabilities(UUID projectId) {
        return projects.requireProjectAccess(projectId)
            .then(Mono.zip(
                permissions.can(PUSH_QUALITY_EVALUATION_READ),
                permissions.can(PUSH_QUALITY_ORACLE_READ),
                permissions.can(PUSH_QUALITY_ANNOTATE),
                permissions.can(PUSH_QUALITY_ADJUDICATE),
                permissions.can(PUSH_QUALITY_EVALUATOR_APPROVE),
                permissions.can(PUSH_QUALITY_EVALUATOR_APPROVE_OVERRIDE),
                permissions.can(PUSH_QUALITY_EVALUATION_POLICY_MANAGE),
                permissions.can(PUSH_QUALITY_GOLDEN_CURATE)
            ))
            .map(access -> {
                boolean canRead = access.getT1();
                boolean canApprove = access.getT5();
                boolean canManagePolicy = access.getT7();
                boolean earlyUi = features.earlyUiEnabled() && canRead;
                boolean fixtures = earlyUi
                    && features.fixtureModeAllowed()
                    && (canApprove || canManagePolicy);
                List<String> reasons = new ArrayList<>();
                if (!features.earlyUiEnabled()) {
                    reasons.add("EARLY_UI_FEATURE_DISABLED");
                } else if (!canRead) {
                    reasons.add("EVALUATION_READ_REQUIRED");
                }
                if (!features.fixtureModeAllowed()) {
                    reasons.add("SERVER_FIXTURES_DISABLED");
                } else if (!fixtures) {
                    reasons.add("INTERNAL_GOVERNANCE_PERMISSION_REQUIRED");
                }
                if (!features.readModelEnabled()) {
                    reasons.add("READ_MODEL_FEATURE_DISABLED");
                }
                if (!features.commandsEnabled()) {
                    reasons.add("COMMANDS_FEATURE_DISABLED");
                }
                if (!features.canonicalRoutesEnabled()) {
                    reasons.add("CANONICAL_ROUTES_FEATURE_DISABLED");
                }
                return new Capabilities(
                    canRead && access.getT2(),
                    features.commandsEnabled() && canApprove,
                    features.commandsEnabled() && canApprove,
                    features.commandsEnabled() && canApprove,
                    features.commandsEnabled() && access.getT6(),
                    features.commandsEnabled() && canManagePolicy,
                    features.commandsEnabled() && access.getT3(),
                    features.commandsEnabled() && access.getT4(),
                    features.commandsEnabled() && access.getT8(),
                    earlyUi,
                    fixtures,
                    features.readModelEnabled() && canRead,
                    features.commandsEnabled(),
                    features.canonicalRoutesEnabled() && earlyUi,
                    List.copyOf(reasons)
                );
            });
    }

    /**
     * Fail closed at the HTTP command boundary. Capabilities alone are not an
     * authorization mechanism: a stale or handcrafted client must not be able
     * to bypass the staged rollout flag.
     */
    public Mono<Void> requireCommandsEnabled(UUID projectId) {
        return capabilities(projectId).flatMap(value -> value.commandsEnabled()
            ? Mono.empty()
            : Mono.error(new com.svedentsov.qa.pushquality.application
                .PushQualityFailure(
                    SERVICE_UNAVAILABLE,
                    "EVALUATOR_QUALITY_COMMANDS_DISABLED"
                ))
        );
    }
}
