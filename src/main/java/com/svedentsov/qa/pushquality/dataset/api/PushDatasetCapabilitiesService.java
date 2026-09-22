package com.svedentsov.qa.pushquality.dataset.api;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.dataset.api.PushDatasetApiDtos.Capabilities;
import com.svedentsov.qa.pushquality.dataset.api.PushDatasetApiDtos.Capability;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_ADJUDICATE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_ANNOTATE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_DATASET_CREATE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_DATASET_EDIT;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_DATASET_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATOR_APPROVE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_GOLDEN_CURATE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_ORACLE_READ;

/**
 * Server-authoritative capability snapshot for the canonical dataset routes.
 *
 * <p>The snapshot is advisory for clients only: every command service repeats
 * its project scope and permission checks, so a stale or handcrafted request
 * cannot use it to bypass authorization.</p>
 */
@Service
public final class PushDatasetCapabilitiesService {

    private static final String AVAILABLE = "AVAILABLE";
    private static final String PERMISSION_REQUIRED = "PERMISSION_REQUIRED";

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;

    public PushDatasetCapabilitiesService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
    }

    public Mono<Capabilities> capabilities(UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        return projects.requireProjectAccess(projectId)
            .then(Mono.zip(
                permissions.can(PUSH_QUALITY_DATASET_READ),
                permissions.can(PUSH_QUALITY_DATASET_CREATE),
                permissions.can(PUSH_QUALITY_DATASET_EDIT),
                permissions.can(PUSH_QUALITY_ORACLE_READ),
                permissions.can(PUSH_QUALITY_ANNOTATE),
                permissions.can(PUSH_QUALITY_ADJUDICATE),
                permissions.can(PUSH_QUALITY_EVALUATOR_APPROVE),
                permissions.can(PUSH_QUALITY_GOLDEN_CURATE)
            ))
            .map(access -> {
                boolean canRead = access.getT1();
                boolean canCreate = canRead && access.getT2();
                boolean canEdit = canRead && access.getT3();
                boolean canViewOracle = canRead && access.getT4();
                boolean canReview = canEdit && canViewOracle && access.getT5();
                boolean canAdjudicate = canEdit && canViewOracle && access.getT6();
                boolean canPreflight = canEdit && canViewOracle;
                boolean canPublish = canEdit && access.getT7();
                boolean canPublishHeldOut = canPublish && access.getT8();
                return new Capabilities(
                    projectId,
                    PushDatasetApiDtos.CONTRACT_VERSION,
                    !canCreate && !canEdit && !canReview && !canAdjudicate
                        && !canPublish,
                    List.of(
                        capability(
                            "READ_DATASET",
                            canRead,
                            List.of(PUSH_QUALITY_DATASET_READ)
                        ),
                        capability(
                            "CREATE_DATASET",
                            canCreate,
                            List.of(PUSH_QUALITY_DATASET_CREATE)
                        ),
                        capability(
                            "EDIT_DATASET",
                            canEdit,
                            List.of(PUSH_QUALITY_DATASET_EDIT)
                        ),
                        capability(
                            "CREATE_ITEM",
                            canCreate,
                            List.of(PUSH_QUALITY_DATASET_CREATE)
                        ),
                        capability(
                            "STAGE_CSV_IMPORT",
                            canCreate,
                            List.of(PUSH_QUALITY_DATASET_CREATE)
                        ),
                        capability(
                            "READ_IMPORT_REPORT",
                            canRead,
                            List.of(PUSH_QUALITY_DATASET_READ)
                        ),
                        capability(
                            "EXPORT_REDACTED",
                            canRead,
                            List.of(PUSH_QUALITY_DATASET_READ)
                        ),
                        capability(
                            "EXPORT_WITH_ORACLE",
                            canViewOracle,
                            List.of(
                                PUSH_QUALITY_DATASET_READ,
                                PUSH_QUALITY_ORACLE_READ
                            )
                        ),
                        capability(
                            "DOWNLOAD_DATASET_EXPORT",
                            canRead,
                            List.of(PUSH_QUALITY_DATASET_READ)
                        ),
                        capability(
                            "EDIT_ITEM",
                            canEdit,
                            List.of(PUSH_QUALITY_DATASET_EDIT)
                        ),
                        capability(
                            "VIEW_ORACLE",
                            canViewOracle,
                            List.of(
                                PUSH_QUALITY_DATASET_READ,
                                PUSH_QUALITY_ORACLE_READ
                            )
                        ),
                        capability(
                            "LABEL_ITEM",
                            canReview,
                            List.of(
                                PUSH_QUALITY_DATASET_EDIT,
                                PUSH_QUALITY_ANNOTATE,
                                PUSH_QUALITY_ORACLE_READ
                            )
                        ),
                        capability(
                            "REVIEW_ITEM",
                            canReview,
                            List.of(
                                PUSH_QUALITY_DATASET_EDIT,
                                PUSH_QUALITY_ANNOTATE,
                                PUSH_QUALITY_ORACLE_READ
                            )
                        ),
                        capability(
                            "ADJUDICATE_ITEM",
                            canAdjudicate,
                            List.of(
                                PUSH_QUALITY_DATASET_EDIT,
                                PUSH_QUALITY_ADJUDICATE,
                                PUSH_QUALITY_ORACLE_READ
                            )
                        ),
                        capability(
                            "PREFLIGHT_READY",
                            canPreflight,
                            List.of(
                                PUSH_QUALITY_DATASET_EDIT,
                                PUSH_QUALITY_ORACLE_READ
                            )
                        ),
                        capability(
                            "PUBLISH_READY",
                            canPublish,
                            List.of(
                                PUSH_QUALITY_DATASET_EDIT,
                                PUSH_QUALITY_EVALUATOR_APPROVE
                            )
                        ),
                        capability(
                            "PUBLISH_HELD_OUT_READY",
                            canPublishHeldOut,
                            List.of(
                                PUSH_QUALITY_DATASET_EDIT,
                                PUSH_QUALITY_EVALUATOR_APPROVE,
                                PUSH_QUALITY_GOLDEN_CURATE
                            )
                        )
                    )
                );
            });
    }

    private static Capability capability(
        String code,
        boolean allowed,
        List<String> requiredPermissions
    ) {
        return new Capability(
            code,
            allowed,
            requiredPermissions,
            allowed ? AVAILABLE : PERMISSION_REQUIRED
        );
    }
}
