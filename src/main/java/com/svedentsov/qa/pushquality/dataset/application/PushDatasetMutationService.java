package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.CreateDatasetRequest;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.CreateItemRequest;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Dataset;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetItem;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.DatasetRevision;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_DATASET_CREATE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_DATASET_EDIT;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;

/**
 * The single idempotent command boundary for dataset, item and revision creation.
 */
@Service
public final class PushDatasetMutationService {
    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushDatasetMutationPort receipts;
    private final PushDatasetService datasets;
    private final PushDatasetTestRunService revisions;
    private final PushDatasetReadyRevisionFreezeService readyRevisionFreezer;
    private final PushDatasetAuditPort audit;
    private final ObjectMapper mapper;

    public PushDatasetMutationService(
        PushProjectScopeAuthorizer projects, PermissionDecisionService permissions,
        PushDatasetMutationPort receipts, PushDatasetService datasets,
        PushDatasetTestRunService revisions,
        PushDatasetReadyRevisionFreezeService readyRevisionFreezer,
        PushDatasetAuditPort audit, ObjectMapper mapper
    ) {
        this.projects = projects;
        this.permissions = permissions;
        this.receipts = receipts;
        this.datasets = datasets;
        this.revisions = revisions;
        this.readyRevisionFreezer = readyRevisionFreezer;
        this.audit = audit;
        this.mapper = mapper.copy()
            .configure(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true)
            .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
    }

    public Mono<Dataset> createDataset(UUID projectId, String key, CreateDatasetRequest request) {
        return execute(projectId, null, key, "CREATE_DATASET", PUSH_QUALITY_DATASET_CREATE, request, Dataset.class,
            () -> datasets.create(projectId, request));
    }

    public Mono<DatasetItem> createItem(
        UUID projectId, UUID datasetId, String key, CreateItemRequest request
    ) {
        return execute(projectId, datasetId, key, "CREATE_ITEM", PUSH_QUALITY_DATASET_CREATE, request, DatasetItem.class,
            () -> datasets.createItem(projectId, datasetId, request));
    }

    public Mono<DatasetRevision> createRevision(
        UUID projectId, UUID datasetId, String key, String ifMatch
    ) {
        if (ifMatch == null || ifMatch.isBlank()) {
            return Mono.error(new PushQualityFailure(PRECONDITION_REQUIRED, "IF_MATCH_REQUIRED"));
        }
        return execute(projectId, datasetId, key, "CREATE_REVISION", PUSH_QUALITY_DATASET_EDIT, Map.of("ifMatch", ifMatch),
            DatasetRevision.class, () -> revisions.createRevision(projectId, datasetId, ifMatch)
                .flatMap(revision -> audit.write(
                    PushDatasetAuditPort.RevisionMutation.created(revision)
                ).thenReturn(revision)));
    }

    public Mono<DatasetRevision> createReadyManifestRevision(
        UUID projectId, UUID datasetId, String key, String ifMatch
    ) {
        if (ifMatch == null || ifMatch.isBlank()) {
            return Mono.error(new PushQualityFailure(
                PRECONDITION_REQUIRED, "PUSH_DATASET_IF_MATCH_REQUIRED"
            ));
        }
        return execute(
            projectId,
            datasetId,
            key,
            "FREEZE_READY_MANIFEST_REVISION",
            PUSH_QUALITY_DATASET_EDIT,
            Map.of("ifMatch", ifMatch),
            DatasetRevision.class,
            () -> readyRevisionFreezer.freeze(
                    projectId, datasetId, UUID.randomUUID(), ifMatch
                )
                .flatMap(revision -> audit.write(
                    PushDatasetAuditPort.RevisionMutation.created(revision)
                ).thenReturn(revision))
        );
    }

    private <T> Mono<T> execute(
        UUID projectId, UUID datasetId, String key, String operation,
        String requiredPermission, Object request, Class<T> responseType,
        Supplier<Mono<T>> mutation
    ) {
        return Mono.defer(() -> {
            if (key == null || key.isBlank() || key.length() > 200) {
                return Mono.error(new PushQualityFailure(BAD_REQUEST,
                    "PUSH_DATASET_MUTATION_IDEMPOTENCY_KEY_INVALID"));
            }
            if (request == null) {
                return Mono.error(new PushQualityFailure(BAD_REQUEST, "PUSH_DATASET_MUTATION_REQUEST_REQUIRED"));
            }
            String keyHash = hash(key.getBytes(StandardCharsets.UTF_8));
            String requestHash;
            try {
                requestHash = hash(mapper.writeValueAsBytes(request));
            } catch (Exception error) {
                return Mono.error(new PushQualityFailure(BAD_REQUEST, "PUSH_DATASET_MUTATION_REQUEST_INVALID"));
            }
            // Recheck authorization on every replay, before exposing any receipt.
            return projects.requireProjectAccess(projectId)
                .flatMap(identity -> permissions.require(requiredPermission).thenReturn(identity))
                .flatMap(identity -> receipts.execute(new PushDatasetMutationPort.Identity(
                    keyHash, operation, projectId, datasetId, actor(identity), requestHash
                ), responseType, mutation));
        });
    }

    private static String actor(PushActor identity) {
        if (identity.userId() != null && !identity.userId().isBlank()) return identity.userId().trim();
        if (identity.username().orElse(null) != null && !identity.username().orElse(null).isBlank())
            return identity.username().orElse(null).trim();
        throw new PushQualityFailure(UNAUTHORIZED, "AUTHENTICATED_ACTOR_REQUIRED");
    }

    private static String hash(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception error) {
            throw new IllegalStateException("PUSH_DATASET_MUTATION_HASH_UNAVAILABLE", error);
        }
    }
}
