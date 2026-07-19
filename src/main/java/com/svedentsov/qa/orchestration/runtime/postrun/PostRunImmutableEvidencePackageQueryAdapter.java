package com.svedentsov.qa.orchestration.runtime.postrun;

import com.svedentsov.qa.orchestration.improvement.contract.ImmutableEvidencePackageQueryPort;
import com.svedentsov.qa.orchestration.improvement.contract.ImprovementScope;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

/** Maps the verified ORCH-501 package to the neutral improvement boundary. */
@Component
final class PostRunImmutableEvidencePackageQueryAdapter implements ImmutableEvidencePackageQueryPort {

    private final PostRunEvidencePackageStore store;

    PostRunImmutableEvidencePackageQueryAdapter(PostRunEvidencePackageStore store) {
        this.store = store;
    }

    @Override
    public Mono<Proof> findById(UUID packageId) {
        return store.findByPackageId(packageId).map(this::proof);
    }

    private Proof proof(FrozenPostRunEvidencePackage frozen) {
        Map<String, Object> scope = frozen.items().stream()
                .filter(item -> "SCOPE_BINDING".equals(item.itemType()))
                .findFirst()
                .map(PostRunEvidenceItem::payload)
                .orElse(Map.of());
        return new Proof(
                frozen.packageId(),
                frozen.trajectoryId(),
                frozen.snapshotHash(),
                frozen.itemSetHash(),
                frozen.itemIds(),
                new ImprovementScope(
                        text(scope.get("tenantId")),
                        text(scope.get("projectId")),
                        text(scope.get("workspaceId")),
                        text(scope.get("sessionId"))
                ),
                frozen.evidence().runtimeModeId(),
                frozen.evidence().runtimeModeFingerprint(),
                frozen.provenance(),
                frozen.integrityStatus(),
                frozen.completenessStatus(),
                frozen.productionEligible(),
                frozen.usableNow()
        );
    }

    private String text(Object value) {
        return value == null ? null : String.valueOf(value).trim();
    }
}
