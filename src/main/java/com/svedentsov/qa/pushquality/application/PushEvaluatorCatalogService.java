package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .StoredEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .StoredEvaluatorPromptVersion;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .Capability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .CapabilityCode;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .EvaluatorAction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .EvaluatorActionCode;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .EvaluatorCapabilities;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .EvaluatorCatalog;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .EvaluatorDetail;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .EvaluatorFacets;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .EvaluatorImplementation;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .EvaluatorOwnership;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .EvaluatorSummary;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .EvaluatorUsage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .EvaluatorUsageRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .FacetOption;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .PolicyRef;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .ResultContract;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .ResultDirection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .ResultValueKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .SecurityDisclosure;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .SourceClauseRef;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .UsageResolutionMode;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .UsageSummary;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .UsageKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts
        .VersionRef;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .OwnershipKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
        .Applicability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
        .MissingContextOutcome;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
        .OutcomeMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
        .PenaltySeverity;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
        .RuleAuthorityStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
        .RuleMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
        .SourceClauseStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.HexFormat;
import java.util.stream.Stream;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_EVALUATOR_ARCHIVE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_EVALUATOR_CREATE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_EVALUATOR_DELETE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_EVALUATOR_EDIT;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_EVALUATOR_RESTORE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_PROFILE_EDIT;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_PROFILE_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_PROMPT_EDIT;

/** Authorized read model over persisted evaluator definitions and versions. */
@Service
public final class PushEvaluatorCatalogService {

    private static final List<String> RESULT_CATEGORIES = List.of(
            "COMPLIANT",
            "MINOR_DEVIATION",
            "MAJOR_DEVIATION",
            "VIOLATION"
    );
    private static final List<String> SPECIAL_STATES = List.of(
            "NOT_APPLICABLE",
            "REVIEW",
            "ABSTAIN",
            "DEFERRED",
            "MISSING"
    );
    private static final String STORED_LIBRARY_ID =
            "stored-evaluator-library";
    private static final String STORED_LIBRARY_VERSION =
            "stored-evaluator-library-v1";
    private static final String STORED_LIBRARY_DIGEST = hash(
            STORED_LIBRARY_ID + '\n' + STORED_LIBRARY_VERSION
    );

    private final PushProjectScopeAuthorizer projectAuthorizer;
    private final PermissionDecisionService permissions;
    private final PushEvaluatorUsagePort usagePort;
    private final PushEvaluatorDefinitionCatalogPort definitionCatalog;
    private final PushEvaluatorPromptVersionPort promptVersions;
    private final Clock clock;
    private PushEvaluatorSeedProvisioner seedProvisioner;

    @Autowired
    public PushEvaluatorCatalogService(
            PushProjectScopeAuthorizer projectAuthorizer,
            PermissionDecisionService permissions,
            PushEvaluatorUsagePort usagePort,
            PushEvaluatorDefinitionCatalogPort definitionCatalog,
            PushEvaluatorPromptVersionPort promptVersions
    ) {
        this(
                projectAuthorizer,
                permissions,
                usagePort,
                definitionCatalog,
                promptVersions,
                Clock.systemUTC()
        );
    }

    PushEvaluatorCatalogService(
            PushProjectScopeAuthorizer projectAuthorizer,
            PermissionDecisionService permissions,
            PushEvaluatorUsagePort usagePort,
            PushEvaluatorDefinitionCatalogPort definitionCatalog,
            PushEvaluatorPromptVersionPort promptVersions,
            Clock clock
    ) {
        this.projectAuthorizer = Objects.requireNonNull(
                projectAuthorizer,
                "projectAuthorizer"
        );
        this.permissions = Objects.requireNonNull(
                permissions,
                "permissions"
        );
        this.usagePort = Objects.requireNonNull(usagePort, "usagePort");
        this.definitionCatalog = Objects.requireNonNull(
                definitionCatalog,
                "definitionCatalog"
        );
        this.promptVersions = Objects.requireNonNull(
                promptVersions,
                "promptVersions"
        );
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Autowired(required = false)
    void setSeedProvisioner(PushEvaluatorSeedProvisioner seedProvisioner) {
        this.seedProvisioner = Objects.requireNonNull(
                seedProvisioner,
                "seedProvisioner"
        );
    }

    public Mono<EvaluatorCatalog> list(
            UUID projectId,
            PushEvaluatorCatalogQuery query
    ) {
        Objects.requireNonNull(query, "query");
        return authorizeRead(projectId)
                .then(ensureSeed(projectId))
                .then(Mono.zip(
                        permissions.can(PUSH_QUALITY_PROFILE_EDIT),
                        usage(projectId),
                        projectedDefinitions(projectId).collectList()
                ))
                .map(result -> catalog(
                        projectId,
                        query,
                        result.getT1(),
                        result.getT2(),
                        result.getT3()
                ));
    }

    public Mono<EvaluatorDetail> detail(
            UUID projectId,
            String evaluatorCode
    ) {
        return authorizeRead(projectId)
                .then(ensureSeed(projectId))
                .then(Mono.zip(
                        permissions.can(PUSH_QUALITY_PROFILE_EDIT),
                        usage(projectId),
                        projection(projectId, evaluatorCode)
                ))
                .map(result -> detail(
                        projectId,
                        result.getT3(),
                        result.getT1(),
                        result.getT2()
                ));
    }

    public Mono<EvaluatorDetail> historicalDetail(
            UUID projectId,
            String evaluatorCode,
            String policyVersion
    ) {
        return authorizeRead(projectId)
                .then(ensureSeed(projectId))
                .then(Mono.zip(
                        permissions.can(PUSH_QUALITY_PROFILE_EDIT),
                        usage(projectId),
                        projection(projectId, evaluatorCode)
                ))
                .map(result -> {
                    EvaluatorProjection projection = result.getT3();
                    Optional<StoredEvaluatorPromptVersion> requested =
                            projection.versions().stream()
                                    .filter(version -> versionRefVersion(
                                            version
                                    ).equals(policyVersion)
                                            || version.evaluatorVersionId()
                                            .toString().equals(policyVersion))
                                    .findFirst();
                    boolean exactDefinitionRevision = projection.versions()
                            .isEmpty()
                            && definitionVersion(projection.definition())
                            .equals(policyVersion);
                    if (requested.isEmpty() && !exactDefinitionRevision) {
                        throw new PushQualityFailure(
                                PushQualityFailure.FailureKind.NOT_FOUND,
                                "PUSH_EVALUATOR_VERSION_NOT_FOUND"
                        );
                    }
                    return detail(
                            projectId,
                            exactDefinitionRevision
                                    ? projection
                                    : projection.withCurrent(requested),
                            result.getT1(),
                            result.getT2()
                    );
                });
    }

    public Mono<EvaluatorUsage> evaluatorUsage(
            UUID projectId,
            String evaluatorCode
    ) {
        return authorizeRead(projectId)
                .then(ensureSeed(projectId))
                .then(Mono.defer(() -> {
                    return projection(projectId, evaluatorCode)
                            .zipWith(usage(projectId))
                            .map(result ->
                            new EvaluatorUsage(
                                    projectId,
                                    result.getT1().definition()
                                            .evaluatorCode(),
                                    result.getT1().current()
                                            .map(PushEvaluatorCatalogService
                                                    ::versionRefVersion)
                                            .orElse(definitionVersion(
                                                    result.getT1()
                                                            .definition()
                                            )),
                                    result.getT2().summary(
                                            result.getT1().definition()
                                                    .evaluatorCode()
                                    ),
                                    result.getT2().rows(
                                            result.getT1().definition()
                                                    .evaluatorCode()
                                    )
                            ));
                }));
    }

    private Mono<Void> ensureSeed(UUID projectId) {
        return seedProvisioner == null
                ? Mono.empty()
                : seedProvisioner.ensure(projectId);
    }

    public Mono<EvaluatorCapabilities> capabilities(UUID projectId) {
        return authorizeRead(projectId)
                .then(Mono.zip(
                        can(PUSH_QUALITY_PROFILE_EDIT),
                        can(PUSH_QUALITY_PROMPT_EDIT),
                        can(PUSH_QUALITY_EVALUATOR_CREATE),
                        can(PUSH_QUALITY_EVALUATOR_EDIT),
                        can(PUSH_QUALITY_EVALUATOR_ARCHIVE),
                        can(PUSH_QUALITY_EVALUATOR_RESTORE),
                        can(PUSH_QUALITY_EVALUATOR_DELETE)
                ))
                .map(decisions -> capabilities(
                        projectId,
                        decisions.getT1(),
                        decisions.getT2(),
                        decisions.getT3(),
                        decisions.getT4(),
                        decisions.getT5(),
                        decisions.getT6(),
                        decisions.getT7()
                ));
    }

    private EvaluatorCatalog catalog(
            UUID projectId,
            PushEvaluatorCatalogQuery query,
            boolean canConfigure,
            UsageProjection usage,
            List<EvaluatorProjection> projectDefinitions
    ) {
        List<EvaluatorSummary> all = projectDefinitions.stream()
                .map(projection -> summary(
                        projectId,
                        projection,
                        canConfigure,
                        usage
                ))
                .collect(java.util.stream.Collectors.toCollection(
                        ArrayList::new
                ));
        List<EvaluatorSummary> filtered = all.stream()
                .filter(summary -> matches(summary, query))
                .collect(java.util.stream.Collectors.toCollection(
                        ArrayList::new
                ));
        sort(filtered, query.sort());
        int from = Math.min(query.offset(), filtered.size());
        int to = Math.min(from + query.limit(), filtered.size());
        return new EvaluatorCatalog(
                PushEvaluatorCatalogContracts.CONTRACT_VERSION,
                PushEvaluatorCatalogContracts.CATALOG_VERSION,
                projectId,
                "ru-RU",
                clock.instant(),
                policyRef(projectDefinitions),
                all.size(),
                filtered.size(),
                query.limit(),
                query.offset(),
                filters(query),
                facets(all),
                filtered.subList(from, to)
        );
    }

    private EvaluatorDetail detail(
            UUID projectId,
            EvaluatorProjection projection,
            boolean canConfigure,
            UsageProjection usage
    ) {
        EvaluatorSummary summary = summary(
                projectId,
                projection,
                canConfigure,
                usage
        );
        List<RuleMechanism> mechanisms = mechanisms(projection);
        boolean semantic = mechanisms.contains(RuleMechanism.SEMANTIC);
        String owner = projection.definition().ownership()
                == OwnershipKind.PROJECT
                ? "PROJECT_OWNER" : "PLATFORM_OWNER";
        List<VersionRef> history = projection.versions().stream()
                .map(version -> versionRef(
                        projection.definition(),
                        Optional.of(version)
                ))
                .toList();
        if (history.isEmpty()) {
            history = List.of(summary.versionRef());
        }
        return new EvaluatorDetail(
                summary,
                semantic ? List.of("EVALUATOR_PROMPT")
                        : List.of("SYSTEM_INPUT"),
                List.of(),
                new EvaluatorOwnership(owner, owner, owner),
                List.of(new SourceClauseRef(
                        "STORED_EVALUATOR_DEFINITION",
                        "STORED",
                        "STORED",
                        "NO_EXCEPTION"
                )),
                new EvaluatorImplementation(
                        mechanisms,
                        semantic ? "NOT_APPLICABLE"
                                : "STORED_SYSTEM_EVALUATOR",
                        semantic ? "CONFIGURABLE_EVALUATOR_EXECUTE"
                                : "NOT_APPLICABLE",
                        semantic ? "EVALUATOR_OWNED_VERSION"
                                : "NOT_APPLICABLE",
                        false,
                        null
                ),
                history,
                new SecurityDisclosure(false, false, false, false)
        );
    }

    private EvaluatorSummary summary(
            UUID projectId,
            EvaluatorProjection projection,
            boolean canConfigure,
            UsageProjection usage
    ) {
        StoredEvaluatorDefinition definition = projection.definition();
        List<RuleMechanism> mechanisms = mechanisms(projection);
        boolean reference = mechanisms.contains(
                RuleMechanism.REFERENCE_CONTEXT
        );
        return new EvaluatorSummary(
                definition.evaluatorCode(),
                definition.ownership(),
                definition.lifecycleState(),
                definition.definitionRevision(),
                definitionEtag(definition),
                definition.familyCode(),
                definition.label(),
                definition.description(),
                mechanisms,
                resultContract(mechanisms),
                mechanisms.contains(RuleMechanism.SEMANTIC)
                        ? RuleAuthorityStatus.ADVISORY_ONLY
                        : RuleAuthorityStatus.DECISION_ELIGIBLE,
                Applicability.ALWAYS,
                reference ? MissingContextOutcome.DEFERRED
                        : MissingContextOutcome.NO_CONTEXT_REQUIRED,
                reference ? PenaltySeverity.HIGH : PenaltySeverity.MEDIUM,
                reference,
                versionRef(definition, projection.current()),
                definition.ownership() == OwnershipKind.PROJECT
                        ? "PROJECT_OWNER" : "PLATFORM_OWNER",
                SourceClauseStatus.RULE_MAPPED,
                usage.summary(definition.evaluatorCode()),
                actions(
                        projectId,
                        definition.evaluatorCode()
                )
        );
    }

    private reactor.core.publisher.Flux<EvaluatorProjection>
            projectedDefinitions(UUID projectId) {
        return definitionCatalog.findAll(projectId)
                .concatMap(definition -> promptVersions.findCurrent(
                                projectId,
                                definition.evaluatorCode()
                        )
                        .map(Optional::of)
                        .defaultIfEmpty(Optional.empty())
                        .map(current -> new EvaluatorProjection(
                                definition,
                                current.map(List::of).orElseGet(List::of),
                                current
                        )));
    }

    private Mono<EvaluatorProjection> projection(
            UUID projectId,
            String evaluatorCode
    ) {
        if (evaluatorCode == null || evaluatorCode.isBlank()) {
            return Mono.error(notFound());
        }
        String normalized = evaluatorCode.trim();
        return definitionCatalog.findAll(projectId)
                .filter(definition -> definition.evaluatorCode().equals(
                        normalized
                ))
                .next()
                .switchIfEmpty(Mono.error(notFound()))
                .flatMap(definition -> promptVersions.findHistory(
                                projectId,
                                normalized
                        )
                        .collectList()
                        .map(versions -> new EvaluatorProjection(
                                definition,
                                versions,
                                versions.stream()
                                        .filter(StoredEvaluatorPromptVersion
                                                ::current)
                                        .findFirst()
                        )));
    }

    private static String definitionEtag(
            StoredEvaluatorDefinition definition
    ) {
        return "\"push-evaluator-definition-"
                + definition.evaluatorCode() + "-"
                + definition.definitionRevision() + "\"";
    }

    private Mono<Void> authorizeRead(UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        return projectAuthorizer.requireProjectAccess(projectId)
                .then(permissions.require(PUSH_QUALITY_PROFILE_READ));
    }

    private Mono<Boolean> can(String permission) {
        Mono<Boolean> decision = permissions.can(permission);
        return decision == null
                ? Mono.just(false)
                : decision.defaultIfEmpty(false);
    }

    private static PolicyRef policyRef(
            List<EvaluatorProjection> definitions
    ) {
        String catalogDigest = hash(definitions.stream()
                .sorted(Comparator.comparing(value -> value.definition()
                        .evaluatorCode()))
                .map(value -> definitionDigest(
                        value.definition(),
                        value.current()
                ))
                .collect(java.util.stream.Collectors.joining("\n")));
        return new PolicyRef(
                STORED_LIBRARY_ID,
                STORED_LIBRARY_VERSION,
                STORED_LIBRARY_DIGEST,
                catalogDigest
        );
    }

    private static ResultContract resultContract(
            List<RuleMechanism> mechanisms
    ) {
        boolean semantic = mechanisms.contains(RuleMechanism.SEMANTIC);
        return new ResultContract(
                ResultValueKind.CATEGORICAL,
                ResultDirection.HIGHER_IS_BETTER,
                RESULT_CATEGORIES,
                SPECIAL_STATES,
                semantic ? OutcomeMapping.ADVISORY_NO_SCORE
                        : OutcomeMapping.BINARY_DETERMINISTIC_100_0,
                true,
                false
        );
    }

    private static List<RuleMechanism> mechanisms(
            EvaluatorProjection projection
    ) {
        if (projection.current().isPresent()
                || projection.definition().ownership()
                == OwnershipKind.PROJECT) {
            return List.of(RuleMechanism.SEMANTIC);
        }
        if (projection.definition().familyCode().contains("REFERENCE")) {
            return List.of(RuleMechanism.REFERENCE_CONTEXT);
        }
        return List.of(RuleMechanism.DETERMINISTIC);
    }

    private static VersionRef versionRef(
            StoredEvaluatorDefinition definition,
            Optional<StoredEvaluatorPromptVersion> version
    ) {
        return new VersionRef(
                STORED_LIBRARY_ID,
                version.map(PushEvaluatorCatalogService::versionRefVersion)
                        .orElseGet(() -> definitionVersion(definition)),
                STORED_LIBRARY_DIGEST,
                definition.evaluatorCode(),
                version.map(StoredEvaluatorPromptVersion::evaluatorVersionId)
                        .orElse(null),
                definitionDigest(definition, version)
        );
    }

    private static String versionRefVersion(
            StoredEvaluatorPromptVersion version
    ) {
        return "stored-evaluator-version-" + version.version();
    }

    private static String definitionVersion(
            StoredEvaluatorDefinition definition
    ) {
        return "stored-definition-revision-"
                + definition.definitionRevision();
    }

    private static String definitionDigest(
            StoredEvaluatorDefinition definition,
            Optional<StoredEvaluatorPromptVersion> version
    ) {
        String promptIdentity = version
                .map(value -> value.evaluatorVersionId() + "\n"
                        + value.version() + "\n" + value.promptDigest())
                .orElse("NO_STORED_PROMPT_VERSION");
        return hash(definition.evaluatorCode() + '\n'
                + definition.familyCode() + '\n'
                + definition.ownership() + '\n'
                + definition.lifecycleState() + '\n'
                + definition.definitionRevision() + '\n'
                + definition.label() + '\n'
                + definition.description() + '\n'
                + promptIdentity);
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest
                    .getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not digest stored evaluator catalog",
                    error
            );
        }
    }

    private Mono<UsageProjection> usage(UUID projectId) {
        return usagePort.load(projectId)
                .collectList()
                .map(documents -> UsageProjection.available(
                        projectId,
                        documents
                ))
                .onErrorReturn(UsageProjection.unavailable());
    }

    private record EvaluatorProjection(
            StoredEvaluatorDefinition definition,
            List<StoredEvaluatorPromptVersion> versions,
            Optional<StoredEvaluatorPromptVersion> current
    ) {
        private EvaluatorProjection {
            definition = Objects.requireNonNull(definition, "definition");
            versions = List.copyOf(versions);
            current = Objects.requireNonNull(current, "current");
            UUID currentVersionId = current
                    .map(StoredEvaluatorPromptVersion::evaluatorVersionId)
                    .orElse(null);
            if (currentVersionId != null
                    && versions.stream().noneMatch(version ->
                    version.evaluatorVersionId().equals(currentVersionId))) {
                throw new IllegalArgumentException(
                        "Current evaluator version must belong to history"
                );
            }
        }

        private EvaluatorProjection withCurrent(
                Optional<StoredEvaluatorPromptVersion> version
        ) {
            return new EvaluatorProjection(definition, versions, version);
        }
    }

    private record UsageProjection(
            boolean available,
            Map<String, List<EvaluatorUsageRow>> rowsByCode
    ) {

        private UsageProjection {
            rowsByCode = Map.copyOf(rowsByCode);
        }

        static UsageProjection unavailable() {
            return new UsageProjection(false, Map.of());
        }

        static UsageProjection available(
                UUID projectId,
                List<PushEvaluatorUsagePort.UsageDocument> documents
        ) {
            Map<String, List<EvaluatorUsageRow>> mutable =
                    new LinkedHashMap<>();
            for (PushEvaluatorUsagePort.UsageDocument document : documents) {
                PushEvaluatorSelectionResolver.Resolution selection =
                        PushEvaluatorSelectionResolver.resolve(
                                document.form()
                        );
                UsageResolutionMode mode = selection.mode()
                        == PushEvaluatorSelectionResolver.ResolutionMode
                        .EXPLICIT
                        ? UsageResolutionMode.EXPLICIT
                        : UsageResolutionMode.INHERITED_FROM_GROUP;
                EvaluatorUsageRow row = usageRow(
                        projectId,
                        document,
                        mode
                );
                selection.ruleCodes().forEach(code -> mutable
                        .computeIfAbsent(code, ignored -> new ArrayList<>())
                        .add(row));
            }
            Map<String, List<EvaluatorUsageRow>> immutable =
                    new LinkedHashMap<>();
            mutable.forEach((code, rows) -> immutable.put(
                    code,
                    List.copyOf(rows)
            ));
            return new UsageProjection(true, immutable);
        }

        UsageSummary summary(String evaluatorCode) {
            if (!available) {
                return new UsageSummary(
                        false,
                        0,
                        0,
                        0,
                        0,
                        UsageResolutionMode.INHERITED_FROM_GROUP,
                        "USAGE_PROJECTION_UNAVAILABLE"
                );
            }
            List<EvaluatorUsageRow> rows = rows(evaluatorCode);
            return new UsageSummary(
                    true,
                    count(rows, UsageKind.PUBLISHED),
                    count(rows, UsageKind.ACTIVE_DRAFT),
                    (int) rows.stream().filter(row ->
                            row.kind() == UsageKind.PUBLISHED
                                    && row.defaultProfile()).count(),
                    count(rows, UsageKind.HISTORICAL),
                    rows.stream().anyMatch(row -> row.resolutionMode()
                            == UsageResolutionMode.EXPLICIT)
                            ? UsageResolutionMode.EXPLICIT
                            : UsageResolutionMode.INHERITED_FROM_GROUP,
                    "AVAILABLE"
            );
        }

        List<EvaluatorUsageRow> rows(String evaluatorCode) {
            return rowsByCode.getOrDefault(evaluatorCode, List.of());
        }

        private static int count(
                List<EvaluatorUsageRow> rows,
                UsageKind kind
        ) {
            return Math.toIntExact(rows.stream()
                    .filter(row -> row.kind() == kind)
                    .count());
        }

        private static EvaluatorUsageRow usageRow(
                UUID projectId,
                PushEvaluatorUsagePort.UsageDocument document,
                UsageResolutionMode mode
        ) {
            String root = "/ai-agent-testing/push-quality/profiles";
            String project = "?projectId=" + projectId;
            String href = document.kind() == UsageKind.ACTIVE_DRAFT
                    ? root + "/drafts/" + document.draftId() + project
                    : root + "/" + document.profileFamilyId()
                    + "/versions/" + document.version() + project;
            return new EvaluatorUsageRow(
                    document.kind(),
                    document.profileFamilyId(),
                    document.profileId(),
                    document.draftId(),
                    document.version(),
                    document.profileName(),
                    document.defaultProfile(),
                    mode,
                    href
            );
        }
    }

    private static List<EvaluatorAction> actions(
            UUID projectId,
            String evaluatorCode
    ) {
        String project = projectId.toString();
        return List.of(new EvaluatorAction(
                EvaluatorActionCode.VIEW_DETAIL,
                true,
                "/ai-agent-testing/push-quality/evaluators"
                        + "?projectId=" + project
                        + "&peek=" + evaluatorCode,
                "AVAILABLE"
        ));
    }

    private static EvaluatorFacets facets(List<EvaluatorSummary> values) {
        return new EvaluatorFacets(
                facet(values.stream().map(EvaluatorSummary::familyCode)),
                facet(values.stream().flatMap(value ->
                        value.mechanisms().stream().map(Enum::name))),
                facet(values.stream().map(value ->
                        value.authority().name())),
                facet(values.stream().map(value ->
                        value.applicability().name())),
                facet(values.stream().map(value ->
                        value.sourceStatus().name())),
                facet(values.stream().map(value ->
                        value.lifecycleState().name()))
        );
    }

    private static List<FacetOption> facet(Stream<String> values) {
        Map<String, Integer> counts = new java.util.TreeMap<>();
        values.forEach(value -> counts.merge(value, 1, Integer::sum));
        return counts.entrySet().stream()
                .map(entry -> new FacetOption(
                        entry.getKey(),
                        entry.getValue()
                ))
                .toList();
    }

    private static boolean matches(
            EvaluatorSummary value,
            PushEvaluatorCatalogQuery query
    ) {
        if (query.q() != null) {
            String needle = query.q().toLowerCase(Locale.ROOT);
            String haystack = (value.evaluatorCode() + " " + value.label()
                    + " " + value.description()).toLowerCase(Locale.ROOT);
            if (!haystack.contains(needle)) {
                return false;
            }
        }
        return (query.familyCode() == null
                || value.familyCode().equals(query.familyCode()))
                && (query.mechanism() == null
                || value.mechanisms().contains(query.mechanism()))
                && (query.authority() == null
                || value.authority() == query.authority())
                && (query.applicability() == null
                || value.applicability() == query.applicability())
                && (query.referenceRequired() == null
                || value.referenceRequired()
                == query.referenceRequired())
                && switch (query.lifecycle()) {
                    case CURRENT -> value.lifecycleState()
                            != LifecycleState.ARCHIVED;
                    case ACTIVE -> value.lifecycleState()
                            == LifecycleState.ACTIVE;
                    case DRAFT -> value.lifecycleState()
                            == LifecycleState.DRAFT;
                    case ARCHIVED -> value.lifecycleState()
                            == LifecycleState.ARCHIVED;
                    case ALL -> true;
                };
    }

    private static void sort(
            List<EvaluatorSummary> values,
            PushEvaluatorCatalogQuery.Sort sort
    ) {
        Comparator<EvaluatorSummary> comparator = switch (sort) {
            case POLICY_ORDER -> null;
            case NAME -> Comparator.comparing(EvaluatorSummary::label);
            case FAMILY -> Comparator.comparing(
                    EvaluatorSummary::familyCode
            );
            case METHOD -> Comparator.comparing(value ->
                    value.mechanisms().get(0).name());
            case SEVERITY_AUTHORITY -> Comparator
                    .comparing((EvaluatorSummary value) ->
                            value.authority().name())
                    .thenComparing(value -> value.severity().name());
        };
        if (comparator != null) {
            values.sort(comparator.thenComparing(
                    EvaluatorSummary::evaluatorCode
            ));
        }
    }

    private static Map<String, String> filters(
            PushEvaluatorCatalogQuery query
    ) {
        Map<String, String> result = new LinkedHashMap<>();
        put(result, "familyCode", query.familyCode());
        put(result, "q", query.q());
        put(result, "mechanism", name(query.mechanism()));
        put(result, "authority", name(query.authority()));
        put(result, "applicability", name(query.applicability()));
        if (query.referenceRequired() != null) {
            result.put(
                    "referenceRequired",
                    query.referenceRequired().toString()
            );
        }
        result.put("lifecycle", query.lifecycle().name());
        result.put("sort", query.sort().name());
        return result;
    }

    private static String name(Enum<?> value) {
        return value == null ? null : value.name();
    }

    private static void put(
            Map<String, String> target,
            String key,
            String value
    ) {
        if (value != null) {
            target.put(key, value);
        }
    }

    private static EvaluatorCapabilities capabilities(
            UUID projectId,
            boolean canConfigure,
            boolean canReadRawPrompt,
            boolean canCreateEvaluator,
            boolean canEditEvaluator,
            boolean canArchiveEvaluator,
            boolean canRestoreEvaluator,
            boolean canDeleteEvaluator
    ) {
        return new EvaluatorCapabilities(
                projectId,
                PushEvaluatorCatalogContracts.CONTRACT_VERSION,
                !canConfigure && !canReadRawPrompt
                        && !canCreateEvaluator
                        && !canEditEvaluator
                        && !canArchiveEvaluator
                        && !canRestoreEvaluator
                        && !canDeleteEvaluator,
                List.of(
                        capability(
                                CapabilityCode.READ_LIBRARY,
                                true,
                                PUSH_QUALITY_PROFILE_READ,
                                "AVAILABLE"
                        ),
                        capability(
                                CapabilityCode.VIEW_EVALUATOR_DETAIL,
                                true,
                                PUSH_QUALITY_PROFILE_READ,
                                "AVAILABLE"
                        ),
                        capability(
                                CapabilityCode.VIEW_EVALUATOR_USAGE,
                                true,
                                PUSH_QUALITY_PROFILE_READ,
                                "AVAILABLE"
                        ),
                        capability(
                                CapabilityCode.VIEW_RAW_EVALUATOR_PROMPT,
                                canReadRawPrompt,
                                PUSH_QUALITY_PROMPT_EDIT,
                                canReadRawPrompt
                                        ? "AVAILABLE"
                                        : "PERMISSION_REQUIRED"
                        ),
                        capability(
                                CapabilityCode
                                        .CONFIGURE_EVALUATOR_IN_PROFILE,
                                canConfigure,
                                PUSH_QUALITY_PROFILE_EDIT,
                                canConfigure
                                        ? "AVAILABLE"
                                        : "PERMISSION_REQUIRED"
                        ),
                        capability(
                                CapabilityCode.CREATE_EVALUATOR,
                                canCreateEvaluator,
                                PUSH_QUALITY_EVALUATOR_CREATE,
                                permissionReason(canCreateEvaluator)
                        ),
                        capability(
                                CapabilityCode.EDIT_EVALUATOR,
                                canEditEvaluator,
                                PUSH_QUALITY_EVALUATOR_EDIT,
                                permissionReason(canEditEvaluator)
                        ),
                        capability(
                                CapabilityCode.ARCHIVE_EVALUATOR,
                                canArchiveEvaluator,
                                PUSH_QUALITY_EVALUATOR_ARCHIVE,
                                permissionReason(canArchiveEvaluator)
                        ),
                        capability(
                                CapabilityCode.RESTORE_EVALUATOR,
                                canRestoreEvaluator,
                                PUSH_QUALITY_EVALUATOR_RESTORE,
                                permissionReason(canRestoreEvaluator)
                        ),
                        capability(
                                CapabilityCode.DELETE_EVALUATOR,
                                canDeleteEvaluator,
                                PUSH_QUALITY_EVALUATOR_DELETE,
                                permissionReason(canDeleteEvaluator)
                        )
                )
        );
    }

    private static String permissionReason(boolean allowed) {
        return allowed ? "AVAILABLE" : "PERMISSION_REQUIRED";
    }

    private static Capability capability(
            CapabilityCode code,
            boolean allowed,
            String permission,
            String reason
    ) {
        return new Capability(code, allowed, permission, reason);
    }

    private static PushQualityFailure notFound() {
        return new PushQualityFailure(
                PushQualityFailure.FailureKind.NOT_FOUND,
                "PUSH_EVALUATOR_NOT_FOUND"
        );
    }
}
