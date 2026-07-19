package com.svedentsov.qa.audit.api;

import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * Creates only server-authorized, application-local links for known Audit targets.
 * The destination API independently enforces the same domain permission.
 */
@Service
public final class AuditTargetDeepLinkService {

    private static final String AGENT_RUN_KIND = "AGENT_RUN";
    private static final String AGENT_TRAJECTORY_KIND = "AGENT_TRAJECTORY";

    private final PermissionDecisionService permissions;
    private final AuditTargetReferenceProbe references;

    public AuditTargetDeepLinkService(
            PermissionDecisionService permissions,
            AuditTargetReferenceProbe references
    ) {
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.references = Objects.requireNonNull(references, "references");
    }

    public Mono<AuditApiDtos.EventDetail> authorize(AuditApiDtos.EventDetail detail) {
        if (!eligibleAgentRun(detail)) {
            return Mono.just(detail.withTargetLink(null));
        }
        if ("agent-runtime".equals(detail.event().source().system())) {
            UUID sessionId = detail.event().correlation().sessionId();
            if (sessionId == null) {
                return Mono.just(detail.withTargetLink(null));
            }
            String execution = detail.event().correlation().executionId() == null
                    ? ""
                    : "&executionId=" + detail.event().correlation().executionId();
            return permittedLink(
                    detail,
                    IamPermissionCatalog.ORCHESTRATION_VIEW,
                    references.trajectoryExists(sessionId),
                    new AuditApiDtos.TargetLink(
                            AGENT_TRAJECTORY_KIND,
                            "Открыть траекторию агента",
                            "/ai-agent-testing/trajectories?sessionId=" + sessionId + execution
                    )
            );
        }
        UUID runId = detail.event().correlation().runId();
        return permittedLink(
                detail,
                IamPermissionCatalog.AGENTOPS_VIEW,
                references.agentOpsRunExists(runId),
                new AuditApiDtos.TargetLink(
                        AGENT_RUN_KIND,
                        "Открыть запуск в AgentOps",
                        "/agentops/run-inspector?runId=" + runId
                )
        );
    }

    private Mono<AuditApiDtos.EventDetail> permittedLink(
            AuditApiDtos.EventDetail detail,
            String permission,
            Mono<Boolean> exists,
            AuditApiDtos.TargetLink link
    ) {
        return permissions.can(permission)
                .defaultIfEmpty(false)
                .filter(Boolean.TRUE::equals)
                .flatMap(ignored -> exists.defaultIfEmpty(false))
                .filter(Boolean.TRUE::equals)
                .map(ignored -> detail.withTargetLink(link))
                .defaultIfEmpty(detail.withTargetLink(null));
    }

    private boolean eligibleAgentRun(AuditApiDtos.EventDetail detail) {
        if (detail == null || detail.event() == null || detail.event().correlation() == null
                || detail.event().correlation().runId() == null || detail.event().target() == null) {
            return false;
        }
        String targetType = detail.event().target().type();
        if (targetType == null || !AGENT_RUN_KIND.equals(targetType.trim().toUpperCase(Locale.ROOT).replace('-', '_'))) {
            return false;
        }
        return detail.event().source() != null
                && "AGENT_LIFECYCLE".equals(detail.event().category())
                && ("agent-runtime".equals(detail.event().source().system())
                || "agentops".equals(detail.event().source().system()));
    }
}
