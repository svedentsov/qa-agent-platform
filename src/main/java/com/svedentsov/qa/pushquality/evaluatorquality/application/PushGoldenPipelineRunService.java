package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import java.util.UUID;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_READ;

/** Authorized progress/history only. Admission and ownership are separate server-only workflows. */
@Service
public final class PushGoldenPipelineRunService {
    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushGoldenPipelineRunPort runs;
    public PushGoldenPipelineRunService(PushProjectScopeAuthorizer projects,PermissionDecisionService permissions,PushGoldenPipelineRunPort runs) {
        this.projects=projects; this.permissions=permissions; this.runs=runs;
    }
    public Mono<PushGoldenPipelineRunPort.Run> find(UUID project,UUID run) {
        return read(project).then(runs.find(project,run)).switchIfEmpty(Mono.error(notFound()));
    }
    public Mono<PushGoldenPipelineRunPort.Run> findLatest(UUID project,UUID program) {
        if (program==null) return Mono.error(new PushQualityFailure(PushQualityFailure.FailureKind.BAD_REQUEST,"GOLDEN_PIPELINE_PROGRAM_REQUIRED"));
        return read(project).then(runs.findLatest(project,program)).switchIfEmpty(Mono.error(notFound()));
    }
    public Flux<PushGoldenPipelineRunPort.Run> history(UUID project,UUID program,int limit) {
        if (program==null || limit<1 || limit>100) return Flux.error(new PushQualityFailure(
            PushQualityFailure.FailureKind.BAD_REQUEST,"GOLDEN_PIPELINE_HISTORY_INVALID"));
        return read(project).thenMany(runs.listHistory(project,program,limit));
    }
    private Mono<Void> read(UUID project) {
        return projects.requireProjectAccess(project).then(permissions.require(PUSH_QUALITY_EVALUATION_READ));
    }
    private static PushQualityFailure notFound() {
        return new PushQualityFailure(PushQualityFailure.FailureKind.NOT_FOUND,"GOLDEN_PIPELINE_RUN_NOT_FOUND");
    }
}
