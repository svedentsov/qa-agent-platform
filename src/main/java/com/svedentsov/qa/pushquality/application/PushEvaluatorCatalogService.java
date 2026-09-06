package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorCatalogContracts.*;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.*;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorCatalog;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorDetail;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorVersionView;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.EvaluatorSelection;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.ResolvedEvaluator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.*;
import java.util.stream.Stream;

import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.*;

/**
 * Authorized read model over persisted evaluator definitions and versions.
 */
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
    private final PushPermissionPort permissions;
    private final PushEvaluatorUsagePort usagePort;
    private final PushGlobalEvaluatorPort evaluators;
    private final Clock clock;

    @Autowired
    public PushEvaluatorCatalogService(
        PushProjectScopeAuthorizer projectAuthorizer,
        PushPermissionPort permissions,
        PushEvaluatorUsagePort usagePort,
        PushGlobalEvaluatorPort evaluators
    ) {
        this(
            projectAuthorizer,
            permissions,
            usagePort,
            evaluators,
            Clock.systemUTC()
        );
    }

    PushEvaluatorCatalogService(
        PushProjectScopeAuthorizer projectAuthorizer,
        PushPermissionPort permissions,
        PushEvaluatorUsagePort usagePort,
        PushGlobalEvaluatorPort evaluators,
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
        this.evaluators = Objects.requireNonNull(evaluators, "evaluators");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<EvaluatorCatalog> list(
        UUID projectId,
        PushEvaluatorCatalogQuery query
    ) {
        Objects.requireNonNull(query, "query");
        return authorizeRead(projectId)
            .then(Mono.defer(() -> projectedDefinitions(
                projectId,
                query.lifecycle()
            )
                .collectList()
                .flatMap(definitions -> usage(projectId)
                    .defaultIfEmpty(UsageProjection.unavailable())
                    .map(projectUsage -> catalog(
                        projectId,
                        query,
                        projectUsage,
                        definitions
                    )))))
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Evaluator catalog assembly completed without a value"
            )));
    }

    public Mono<EvaluatorDetail> detail(
        UUID projectId,
        String evaluatorCode
    ) {
        return authorizeRead(projectId)
            .then(Mono.defer(() -> projection(projectId, evaluatorCode)
                .flatMap(projected -> usage(projectId)
                    .defaultIfEmpty(UsageProjection.unavailable())
                    .map(projectUsage -> detail(
                        projectId,
                        projected,
                        projectUsage
                    )))))
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Evaluator detail assembly completed without a value"
            )));
    }

    public Mono<EvaluatorDetail> historicalDetail(
        UUID projectId,
        String evaluatorCode,
        String policyVersion
    ) {
        return authorizeRead(projectId)
            .then(Mono.defer(() -> projection(projectId, evaluatorCode)
                .flatMap(projection -> usage(projectId)
                    .defaultIfEmpty(UsageProjection.unavailable())
                    .map(projectUsage -> {
                        Optional<StoredGlobalEvaluatorVersion> requested =
                            projection.versions().stream()
                                .filter(version -> versionRefVersion(
                                    version
                                ).equals(policyVersion)
                                    || version.versionId()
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
                            projectUsage
                        );
                    }))))
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Historical evaluator detail assembly completed without a value"
            )));
    }

    /**
     * Definition-only library for project readers. Keep this independent of
     * project execution/usage projections and the administrative write service.
     */
    public Mono<GlobalEvaluatorCatalog> definitions(UUID projectId) {
        return authorizeRead(projectId)
            .then(Mono.defer(() -> evaluators.listDefinitions()
                .map(PushGlobalEvaluatorReadProjection::summary)
                .collectList()
                .map(values -> new GlobalEvaluatorCatalog(
                    com.svedentsov.qa.pushquality.domain
                        .PushGlobalEvaluatorContracts.CONTRACT_VERSION,
                    values
                ))));
    }

    /**
     * Project readers may inspect the shared definition without gaining global
     * authoring authority. No execution, dataset or expected-result data is read.
     */
    public Mono<GlobalEvaluatorDetail> definition(
        UUID projectId,
        String evaluatorCode
    ) {
        return authorizeRead(projectId)
            .then(Mono.defer(() -> {
                String code = com.svedentsov.qa.pushquality.domain
                    .PushGlobalEvaluatorContracts.evaluatorCode(evaluatorCode);
                return readDefinition(code)
                    .flatMap(definition -> evaluators.findHistory(code)
                        .map(version -> requireVersionBelongs(code, null, version))
                        .map(PushGlobalEvaluatorReadProjection::versionSummary)
                        .collectList()
                        .map(history -> new GlobalEvaluatorDetail(
                            com.svedentsov.qa.pushquality.domain
                                .PushGlobalEvaluatorContracts.CONTRACT_VERSION,
                            PushGlobalEvaluatorReadProjection.summary(definition),
                            history
                        )));
            }));
    }

    public Mono<GlobalEvaluatorVersionView> definitionVersion(
        UUID projectId,
        String evaluatorCode,
        UUID versionId
    ) {
        Objects.requireNonNull(versionId, "versionId");
        return authorizeRead(projectId)
            .then(Mono.defer(() -> {
                String code = com.svedentsov.qa.pushquality.domain
                    .PushGlobalEvaluatorContracts.evaluatorCode(evaluatorCode);
                return readDefinition(code)
                    .flatMap(definition -> evaluators.findVersion(code, versionId))
                    .map(version -> requireVersionBelongs(code, versionId, version))
                    .map(PushGlobalEvaluatorReadProjection::view)
                    .switchIfEmpty(Mono.error(versionNotFound()));
            }));
    }

    private Mono<StoredGlobalEvaluatorDefinition> readDefinition(String code) {
        return evaluators.findDefinition(code)
            .filter(definition -> code.equals(definition.evaluatorCode()))
            .switchIfEmpty(Mono.error(notFound()));
    }

    private static StoredGlobalEvaluatorVersion requireVersionBelongs(
        String code,
        UUID versionId,
        StoredGlobalEvaluatorVersion version
    ) {
        if (!code.equals(version.definition().evaluatorCode())
            || versionId != null && !versionId.equals(version.versionId())) {
            throw versionNotFound();
        }
        return version;
    }

    private static PushQualityFailure versionNotFound() {
        return new PushQualityFailure(
            PushQualityFailure.FailureKind.NOT_FOUND,
            "PUSH_EVALUATOR_VERSION_NOT_FOUND"
        );
    }

    public Mono<EvaluatorUsage> evaluatorUsage(
        UUID projectId,
        String evaluatorCode
    ) {
        return authorizeRead(projectId)
            .then(Mono.defer(() -> {
                return projection(projectId, evaluatorCode)
                    .zipWith(usage(projectId, true)
                        .defaultIfEmpty(UsageProjection.unavailable()))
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

    public Mono<EvaluatorCapabilities> capabilities(UUID projectId) {
        return authorizeRead(projectId)
            .then(Mono.zip(
                can(PROFILE_EDIT),
                can(PROMPT_EDIT),
                can(EVALUATOR_CREATE),
                can(EVALUATOR_EDIT),
                can(EVALUATOR_ARCHIVE),
                can(EVALUATOR_RESTORE),
                can(EVALUATOR_DELETE)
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
        UsageProjection usage,
        List<EvaluatorProjection> projectDefinitions
    ) {
        List<EvaluatorSummary> all = projectDefinitions.stream()
            .map(projection -> summary(
                projectId,
                projection,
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
        UsageProjection usage
    ) {
        EvaluatorSummary summary = summary(
            projectId,
            projection,
            usage
        );
        List<RuleMechanism> mechanisms = mechanisms(projection);
        boolean semantic = mechanisms.contains(RuleMechanism.SEMANTIC);
        String owner = "PLATFORM_OWNER";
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
                false
            ),
            history,
            new SecurityDisclosure(false, false, false, false)
        );
    }

    private EvaluatorSummary summary(
        UUID projectId,
        EvaluatorProjection projection,
        UsageProjection usage
    ) {
        StoredGlobalEvaluatorDefinition definition = projection.definition();
        List<RuleMechanism> mechanisms = mechanisms(projection);
        List<com.svedentsov.qa.pushquality.domain
            .PushProfileCatalogContracts.ReferenceType> requiredReferences =
            projection.current()
                .map(StoredGlobalEvaluatorVersion::content)
                .map(content -> content.requiredReferenceTypes().stream()
                    .toList())
                .orElseGet(List::of);
        boolean reference = !requiredReferences.isEmpty();
        return new EvaluatorSummary(
            definition.evaluatorCode(),
            definition.lifecycleState(),
            definition.definitionRevision(),
            definitionEtag(definition),
            definition.familyCode(),
            definition.label(),
            definition.description(),
            mechanisms,
            resultContract(projection, mechanisms),
            mechanisms.contains(RuleMechanism.SEMANTIC)
                ? RuleAuthorityStatus.ADVISORY_ONLY
                : RuleAuthorityStatus.DECISION_ELIGIBLE,
            Applicability.ALWAYS,
            reference ? MissingContextOutcome.DEFERRED
                : MissingContextOutcome.NO_CONTEXT_REQUIRED,
            reference ? PenaltySeverity.HIGH : PenaltySeverity.MEDIUM,
            reference,
            requiredReferences,
            versionRef(
                definition,
                projection.current()
            ),
            "PLATFORM_OWNER",
            SourceClauseStatus.RULE_MAPPED,
            usage.summary(definition.evaluatorCode()),
            actions(
                projectId,
                definition.evaluatorCode()
            )
        );
    }

    private reactor.core.publisher.Flux<EvaluatorProjection>
    projectedDefinitions(
        UUID projectId,
        PushEvaluatorCatalogQuery.LifecycleScope lifecycle
    ) {
        return evaluators.listDefinitions()
            .filter(definition -> matchesLifecycle(
                definition.lifecycleState(),
                lifecycle
            ))
            .concatMap(definition -> optional(
                definition.currentVersionId() == null
                    ? Mono.empty()
                    : evaluators.findVersion(
                    definition.evaluatorCode(),
                    definition.currentVersionId()
                )
            ).map(current -> new EvaluatorProjection(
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
        return evaluators.findDefinition(normalized)
            .switchIfEmpty(Mono.error(notFound()))
            .flatMap(definition -> evaluators.findHistory(normalized)
                .collectList()
                .map(versions -> {
                    return new EvaluatorProjection(
                        definition,
                        versions,
                        versions.stream()
                            .filter(StoredGlobalEvaluatorVersion::current)
                            .findFirst()
                    );
                }));
    }

    private static <T> Mono<Optional<T>> optional(Mono<T> source) {
        return (source == null ? Mono.<T>empty() : source)
            .map(Optional::of)
            .defaultIfEmpty(Optional.empty());
    }

    private static String definitionEtag(
        StoredGlobalEvaluatorDefinition definition
    ) {
        return "\"push-evaluator-definition-"
            + definition.evaluatorCode() + "-"
            + definition.definitionRevision() + "\"";
    }

    private Mono<Void> authorizeRead(UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        return projectAuthorizer.requireProjectAccess(projectId)
            .then(permissions.require(PROFILE_READ));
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
        EvaluatorProjection projection,
        List<RuleMechanism> mechanisms
    ) {
        boolean semantic = mechanisms.contains(RuleMechanism.SEMANTIC);
        var scoreScale = projection.current()
            .map(StoredGlobalEvaluatorVersion::runtimeConfiguration)
            .map(PushEvaluatorPromptContracts.RuntimeConfiguration::output)
            .filter(PushEvaluatorPromptContracts.OutputConfiguration::numeric)
            .map(PushEvaluatorPromptContracts.OutputConfiguration::scoreScale)
            .orElse(null);
        if (scoreScale != null) {
            return new ResultContract(
                ResultValueKind.NUMERIC,
                ResultDirection.HIGHER_IS_BETTER,
                List.of(),
                SPECIAL_STATES,
                OutcomeMapping.NUMERIC_LLM_SCORE,
                true,
                false,
                scoreScale
            );
        }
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
        if (projection.current().isPresent()) {
            return List.of(RuleMechanism.SEMANTIC);
        }
        if (projection.definition().familyCode().contains("REFERENCE")) {
            return List.of(RuleMechanism.REFERENCE_CONTEXT);
        }
        return List.of(RuleMechanism.DETERMINISTIC);
    }

    private static VersionRef versionRef(
        StoredGlobalEvaluatorDefinition definition,
        Optional<StoredGlobalEvaluatorVersion> version
    ) {
        return new VersionRef(
            STORED_LIBRARY_ID,
            version.map(PushEvaluatorCatalogService::versionRefVersion)
                .orElseGet(() -> definitionVersion(definition)),
            STORED_LIBRARY_DIGEST,
            definition.evaluatorCode(),
            version.map(StoredGlobalEvaluatorVersion::versionId)
                .orElse(null),
            definitionDigest(definition, version)
        );
    }

    private static String versionRefVersion(
        StoredGlobalEvaluatorVersion version
    ) {
        return "stored-evaluator-version-" + version.version();
    }

    private static String definitionVersion(
        StoredGlobalEvaluatorDefinition definition
    ) {
        return "stored-definition-revision-"
            + definition.definitionRevision();
    }

    private static String definitionDigest(
        StoredGlobalEvaluatorDefinition definition,
        Optional<StoredGlobalEvaluatorVersion> version
    ) {
        if (version.isPresent()) {
            StoredGlobalEvaluatorVersion stored = version.orElseThrow();
            return PushEvaluatorBindingDigest.calculate(
                stored,
                stored.runtimeConfiguration()
            );
        }
        String promptIdentity = version
            .map(value -> value.versionId() + "\n"
                + value.version() + "\n" + value.promptDigest())
            .orElse("NO_STORED_PROMPT_VERSION");
        return hash(definition.evaluatorCode() + '\n'
            + definition.familyCode() + '\n'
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
        return usage(projectId, false);
    }

    private Mono<UsageProjection> usage(UUID projectId, boolean resolveDraftVersions) {
        return usagePort.load(projectId)
            .take(PushEvaluatorUsagePort.MAX_DOCUMENTS + 1L)
            .collectList()
            .flatMap(documents -> {
                if (documents.size() > PushEvaluatorUsagePort.MAX_DOCUMENTS) {
                    return Mono.just(UsageProjection.limitExceeded());
                }
                // Resolve each exact draft selection once. Publications carry their
                // own frozen identity and must never be re-resolved against labels.
                List<UsageVersionKey> draftVersions = documents.stream()
                    .filter(document -> resolveDraftVersions && document.kind() == UsageKind.ACTIVE_DRAFT)
                    .flatMap(document -> document.selections().stream())
                    .map(selection -> new UsageVersionKey(
                        selection.evaluatorCode(), selection.evaluatorVersionId()
                    ))
                    .distinct().toList();
                return Flux.fromIterable(draftVersions)
                    .flatMap(key -> evaluators.findVersion(key.code(), key.versionId())
                        .map(version -> new UsageVersionResolution(
                            key, Optional.of(version), "AVAILABLE"
                        ))
                        .defaultIfEmpty(new UsageVersionResolution(
                            key, Optional.empty(), "EVALUATOR_VERSION_NOT_FOUND"
                        ))
                        .onErrorReturn(new UsageVersionResolution(
                            key, Optional.empty(), "EVALUATOR_VERSION_UNAVAILABLE"
                        )), 8)
                    .collectMap(UsageVersionResolution::key)
                    .map(versions -> UsageProjection.available(projectId, documents, versions));
            })
            .onErrorReturn(PushEvaluatorUsagePort.ProjectionLimitExceeded.class,
                UsageProjection.limitExceeded())
            .onErrorReturn(UsageProjection.unavailable());
    }

    private record UsageVersionKey(String code, UUID versionId) {
    }

    private record UsageVersionResolution(
        UsageVersionKey key,
        Optional<StoredGlobalEvaluatorVersion> version,
        String reasonCode
    ) {
    }

    private record EvaluatorProjection(
        StoredGlobalEvaluatorDefinition definition,
        List<StoredGlobalEvaluatorVersion> versions,
        Optional<StoredGlobalEvaluatorVersion> current
    ) {
        private EvaluatorProjection {
            definition = Objects.requireNonNull(definition, "definition");
            versions = List.copyOf(versions);
            current = Objects.requireNonNull(current, "current");
            UUID currentVersionId = current
                .map(StoredGlobalEvaluatorVersion::versionId)
                .orElse(null);
            if (currentVersionId != null
                && versions.stream().noneMatch(version ->
                version.versionId().equals(currentVersionId))) {
                throw new IllegalArgumentException(
                    "Current evaluator version must belong to history"
                );
            }
        }

        private EvaluatorProjection withCurrent(
            Optional<StoredGlobalEvaluatorVersion> version
        ) {
            return new EvaluatorProjection(
                definition,
                versions,
                version
            );
        }
    }

    private record UsageProjection(
        boolean available,
        Map<String, List<EvaluatorUsageRow>> rowsByCode,
        String reasonCode
    ) {

        private UsageProjection {
            rowsByCode = Map.copyOf(rowsByCode);
        }

        static UsageProjection unavailable() {
            return new UsageProjection(false, Map.of(), "USAGE_PROJECTION_UNAVAILABLE");
        }

        static UsageProjection limitExceeded() {
            return new UsageProjection(false, Map.of(), "USAGE_PROJECTION_LIMIT_EXCEEDED");
        }

        static UsageProjection available(
            UUID projectId,
            List<PushEvaluatorUsagePort.UsageDocument> documents,
            Map<UsageVersionKey, UsageVersionResolution> draftVersions
        ) {
            Map<String, List<EvaluatorUsageRow>> mutable =
                new LinkedHashMap<>();
            for (PushEvaluatorUsagePort.UsageDocument document : documents) {
                UsageResolutionMode mode = UsageResolutionMode.EXPLICIT;
                document.selections().forEach(binding -> mutable
                    .computeIfAbsent(binding.evaluatorCode(), ignored -> new ArrayList<>())
                    .add(usageRow(projectId, document, mode, binding, draftVersions)));
            }
            Map<String, List<EvaluatorUsageRow>> immutable =
                new LinkedHashMap<>();
            mutable.forEach((code, rows) -> immutable.put(
                code,
                List.copyOf(rows)
            ));
            return new UsageProjection(true, immutable, "AVAILABLE");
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
                    reasonCode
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
            UsageResolutionMode mode,
            EvaluatorSelection selection,
            Map<UsageVersionKey, UsageVersionResolution> draftVersions
        ) {
            String root = "/ai-agent-testing/push-quality/profiles";
            String project = "?projectId=" + projectId;
            String href = document.kind() == UsageKind.ACTIVE_DRAFT
                ? root + "/" + document.profileFamilyId()
                  + project + "&draftId=" + document.draftId()
                : root + "/" + document.profileFamilyId()
                  + project + "&version=" + document.version();
            UUID evaluatorVersionId = null;
            Integer evaluatorVersion = null;
            String definitionDigest = null;
            String promptDigest = null;
            UsageResolutionSource source = UsageResolutionSource.UNAVAILABLE;
            String reason = "PUBLICATION_BINDING_MISSING";
            if (document.kind() == UsageKind.ACTIVE_DRAFT) {
                UsageVersionResolution resolved = draftVersions.get(new UsageVersionKey(
                    selection.evaluatorCode(), selection.evaluatorVersionId()
                ));
                reason = resolved == null ? "EVALUATOR_VERSION_UNAVAILABLE" : resolved.reasonCode();
                if (resolved != null && resolved.version().isPresent()) {
                    StoredGlobalEvaluatorVersion version = resolved.version().orElseThrow();
                    if (version.versionId().equals(selection.evaluatorVersionId())
                        && version.definition().evaluatorCode().equals(selection.evaluatorCode())) {
                        evaluatorVersionId = version.versionId();
                        evaluatorVersion = version.version();
                        definitionDigest = PushEvaluatorBindingDigest.calculate(
                            version, version.runtimeConfiguration()
                        );
                        promptDigest = version.promptDigest();
                        source = UsageResolutionSource.DRAFT_EXACT_VERSION;
                    } else {
                        reason = "EVALUATOR_VERSION_BINDING_MISMATCH";
                    }
                }
            } else if (!document.executionBindings().isEmpty()) {
                var matches = document.executionBindings().stream()
                    .filter(value -> value.evaluatorCode().equals(selection.evaluatorCode()))
                    .toList();
                if (matches.size() == 1) {
                    var binding = matches.getFirst();
                    evaluatorVersionId = binding.evaluatorVersionId();
                    evaluatorVersion = binding.evaluatorVersion();
                    definitionDigest = binding.definitionDigest();
                    promptDigest = binding.promptDigest();
                    source = UsageResolutionSource.EVALUATOR_PUBLICATION;
                    reason = "AVAILABLE";
                } else {
                    reason = "PUBLICATION_BINDING_AMBIGUOUS";
                }
            } else {
                List<ResolvedEvaluator> matches = document.resolvedEvaluators().stream()
                    .filter(value -> value.evaluatorCode().equals(selection.evaluatorCode()))
                    .toList();
                if (matches.size() == 1 && matches.getFirst().versionBinding() != null) {
                    ResolvedEvaluator resolved = matches.getFirst();
                    var binding = resolved.versionBinding();
                    if (binding.evaluatorVersionId().equals(selection.evaluatorVersionId())) {
                        evaluatorVersionId = binding.evaluatorVersionId();
                        evaluatorVersion = binding.evaluatorVersion();
                        definitionDigest = resolved.definitionDigest();
                        promptDigest = binding.promptDigest();
                        source = UsageResolutionSource.PUBLICATION_SNAPSHOT;
                        reason = "AVAILABLE";
                    } else {
                        reason = "PUBLICATION_BINDING_MISMATCH";
                    }
                } else if (matches.size() > 1) {
                    reason = "PUBLICATION_BINDING_AMBIGUOUS";
                }
            }
            return new EvaluatorUsageRow(
                document.kind(),
                document.profileFamilyId(),
                document.profileId(),
                document.draftId(),
                document.version(),
                document.profileName(),
                document.defaultProfile(),
                mode,
                href,
                selection.evaluatorVersionId(),
                evaluatorVersionId,
                evaluatorVersion,
                source == UsageResolutionSource.UNAVAILABLE
                    ? UsageBindingMode.UNRESOLVED : UsageBindingMode.PINNED,
                source,
                reason,
                document.draftRevision(),
                document.profileFingerprint(),
                definitionDigest,
                promptDigest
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

    private static boolean matchesLifecycle(
        LifecycleState state,
        PushEvaluatorCatalogQuery.LifecycleScope scope
    ) {
        return switch (scope) {
            case CURRENT -> state != LifecycleState.ARCHIVED;
            case ACTIVE -> state == LifecycleState.ACTIVE;
            case DRAFT -> state == LifecycleState.DRAFT;
            case ARCHIVED -> state == LifecycleState.ARCHIVED;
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
                    PROFILE_READ,
                    "AVAILABLE"
                ),
                capability(
                    CapabilityCode.VIEW_EVALUATOR_DETAIL,
                    true,
                    PROFILE_READ,
                    "AVAILABLE"
                ),
                capability(
                    CapabilityCode.VIEW_EVALUATOR_USAGE,
                    true,
                    PROFILE_READ,
                    "AVAILABLE"
                ),
                capability(
                    CapabilityCode.VIEW_RAW_EVALUATOR_PROMPT,
                    canReadRawPrompt,
                    PROMPT_EDIT,
                    canReadRawPrompt
                        ? "AVAILABLE"
                        : "PERMISSION_REQUIRED"
                ),
                capability(
                    CapabilityCode
                        .CONFIGURE_EVALUATOR_IN_PROFILE,
                    canConfigure,
                    PROFILE_EDIT,
                    canConfigure
                        ? "AVAILABLE"
                        : "PERMISSION_REQUIRED"
                ),
                capability(
                    CapabilityCode.CREATE_EVALUATOR,
                    canCreateEvaluator,
                    EVALUATOR_CREATE,
                    permissionReason(canCreateEvaluator)
                ),
                capability(
                    CapabilityCode.EDIT_EVALUATOR,
                    canEditEvaluator,
                    EVALUATOR_EDIT,
                    permissionReason(canEditEvaluator)
                ),
                capability(
                    CapabilityCode.ARCHIVE_EVALUATOR,
                    canArchiveEvaluator,
                    EVALUATOR_ARCHIVE,
                    permissionReason(canArchiveEvaluator)
                ),
                capability(
                    CapabilityCode.RESTORE_EVALUATOR,
                    canRestoreEvaluator,
                    EVALUATOR_RESTORE,
                    permissionReason(canRestoreEvaluator)
                ),
                capability(
                    CapabilityCode.DELETE_EVALUATOR,
                    canDeleteEvaluator,
                    EVALUATOR_DELETE,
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
