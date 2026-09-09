package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenExecutionCandidatePort;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.*;

/** Explicit curator provenance projection, separate from blind assignment content. */
@Service
public final class PushGoldenExecutionIntakeAuditService {
    public record Page(List<PushGoldenExecutionCandidatePort.Intake> items,UUID nextAfterId) {
        public Page { items=List.copyOf(items); }
    }
    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushGoldenExecutionCandidatePort candidates;
    public PushGoldenExecutionIntakeAuditService(PushProjectScopeAuthorizer projects,PermissionDecisionService permissions,
        PushGoldenExecutionCandidatePort candidates) {
        this.projects=java.util.Objects.requireNonNull(projects); this.permissions=java.util.Objects.requireNonNull(permissions);
        this.candidates=java.util.Objects.requireNonNull(candidates);
    }
    public Mono<Page> read(UUID project,UUID dataset,UUID candidate,UUID after,int limit) {
        if(project==null || dataset==null || candidate==null || limit<1 || limit>100)
            return Mono.error(new PushQualityFailure(PushQualityFailure.FailureKind.BAD_REQUEST,"GOLDEN_INTAKE_AUDIT_QUERY_INVALID"));
        return Mono.defer(()->projects.requireProjectAccess(project))
            .switchIfEmpty(Mono.error(new PushQualityFailure(PushQualityFailure.FailureKind.NOT_FOUND,"GOLDEN_INTAKE_AUDIT_UNAVAILABLE")))
            .flatMap(identity->permissions.require(PUSH_QUALITY_GOLDEN_CURATE)
                .then(Mono.defer(()->permissions.require(PUSH_QUALITY_PROFILE_READ)))
                .then(Mono.defer(()->permissions.require(PUSH_QUALITY_LLM_TRACE_READ))))
            .then(Mono.defer(()->candidates.intakes(project,dataset,candidate,after,limit+1).collectList()))
            .map(rows->{
                if(rows.stream().anyMatch(row->!candidate.equals(row.candidateId()) || !dataset.equals(row.datasetId())
                    || !project.equals(row.source().projectId()))) throw new PushQualityFailure(
                        PushQualityFailure.FailureKind.CONFLICT,"GOLDEN_INTAKE_AUDIT_SCOPE_CHANGED");
                var page=rows.subList(0,Math.min(limit,rows.size()));
                return new Page(page,rows.size()>limit?page.getLast().id():null);
            });
    }
}
