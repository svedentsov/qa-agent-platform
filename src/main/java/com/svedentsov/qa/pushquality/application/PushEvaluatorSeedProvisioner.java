package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort.ActivateDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort.CreateDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort.MakeDraftDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort.MutationMetadata;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort.StoredEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort.EvaluatorPromptArtifactReservation;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort.PublishEvaluatorPromptVersionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort.ReserveEvaluatorPromptArtifactCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTemplatePort.StoredTemplateVersion;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts.OwnershipKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputVariable;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelBindingMode;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.IssueSeverity;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.PromptProtection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptLintContracts.EvaluatorPromptSlotLintIssue;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.PublishedProjectDictionaryVersion;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.VersionStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Copies published database templates into ordinary project storage.
 *
 * <p>Catalog reads and model execution never consult Java or classpath prompt
 * defaults: both consume the definition and the exact prompt version persisted
 * by this component, including its source template UUID.</p>
 */
@Component
public final class PushEvaluatorSeedProvisioner {

    private static final String ACTOR = "push-evaluator-seed";

    private final PushEvaluatorTemplatePort templates;
    private final PushEvaluatorDefinitionPort definitions;
    private final PushEvaluatorPromptVersionPort versions;
    private final PushEvaluatorPromptArtifactPort artifacts;
    private final PushProjectDictionaryPort dictionaries;
    private final PushEvaluatorPromptCompiler compiler;
    private final Clock clock;
    private final ConcurrentHashMap<UUID, Mono<Void>> projects =
        new ConcurrentHashMap<>();

    public PushEvaluatorSeedProvisioner(
        PushEvaluatorTemplatePort templates,
        PushEvaluatorDefinitionPort definitions,
        PushEvaluatorPromptVersionPort versions,
        PushEvaluatorPromptArtifactPort artifacts,
        PushProjectDictionaryPort dictionaries,
        PushEvaluatorPromptCompiler compiler,
        Clock clock
    ) {
        this.templates = Objects.requireNonNull(templates, "templates");
        this.definitions = Objects.requireNonNull(definitions, "definitions");
        this.versions = Objects.requireNonNull(versions, "versions");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.dictionaries = Objects.requireNonNull(
            dictionaries,
            "dictionaries"
        );
        this.compiler = Objects.requireNonNull(compiler, "compiler");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Materializes all initial definitions and prompt v1 records once.
     */
    public Mono<Void> ensure(UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        return projects.computeIfAbsent(projectId, ignored -> Flux.concat(
                templates.listDefinitions()
                    .filter(definition ->
                        definition.lifecycleState()
                            != LifecycleState.ARCHIVED
                            && definition
                            .productionVersionId() != null)
                    .concatMap(definition -> templates
                        .findProduction(
                            definition.evaluatorCode()
                        )
                        .switchIfEmpty(Mono.error(
                            new IllegalStateException(
                                "Production evaluator "
                                    + "template is "
                                    + "missing: "
                                    + definition
                                    .evaluatorCode()
                            )
                        )))
                    .switchIfEmpty(Flux.error(
                        new IllegalStateException(
                            "Published evaluator template "
                                + "catalog is empty"
                        )
                    ))
                    .concatMap(template -> ensurePrompt(
                        projectId,
                        configurableSeed(template)
                    )),
                Flux.fromIterable(
                        PushPackagedEvaluatorRegistry
                            .systemDefinitions()
                    )
                    .concatMap(system -> ensureDefinition(
                        projectId,
                        definitionSeed(system)
                    ).then())
            )
            .then()
            .doOnError(error -> projects.remove(projectId))
            .cache()).then();
    }

    private Mono<Void> ensurePrompt(UUID projectId, PromptSeed seed) {
        return ensureDefinition(projectId, seed.definition())
            .flatMap(storedDefinition -> versions.findDefinition(
                    projectId,
                    seed.code()
                )
                .flatMap(definition -> requireCompatible(
                    definition,
                    seed
                ).flatMap(compatible -> {
                    if (compatible.currentVersionId() == null
                        && compatible.productionVersionId()
                        == null) {
                        return persistInitialPrompt(projectId, seed);
                    }
                    if (compatible.currentVersionId() == null
                        || compatible.productionVersionId()
                        == null) {
                        return Mono.error(new IllegalStateException(
                            "Evaluator seed prompt labels are "
                                + "inconsistent: "
                                + seed.code()
                        ));
                    }
                    return versions.findCurrent(
                            projectId,
                            seed.code()
                        )
                        .switchIfEmpty(Mono.error(
                            new IllegalStateException(
                                "Evaluator seed prompt "
                                    + "current "
                                    + "version is "
                                    + "missing: "
                                    + seed.code()
                            )
                        ))
                        .flatMap(current -> reconcilePrompt(
                            projectId,
                            seed,
                            compatible,
                            current
                        ));
                }).thenReturn(true))
                .switchIfEmpty(Mono.defer(() -> persistInitialPrompt(
                    projectId,
                    seed
                ).thenReturn(true)))
                .then()
                .onErrorResume(
                    RequiredReferencesUnavailable.class,
                    ignored -> makeDraft(
                        projectId,
                        seed,
                        storedDefinition
                    )
                ));
    }

    private static Mono<PushEvaluatorPromptVersionPort
        .StoredEvaluatorPromptDefinition> requireCompatible(
        PushEvaluatorPromptVersionPort.StoredEvaluatorPromptDefinition
            definition,
        PromptSeed seed
    ) {
        if (!definition.familyCode().equals(seed.definition().familyCode())
            || definition.taskType() != seed.taskType()) {
            return Mono.error(new IllegalStateException(
                "Evaluator seed conflicts with stored prompt definition: "
                    + seed.code()
            ));
        }
        return Mono.just(definition);
    }

    private Mono<StoredEvaluatorDefinition> ensureDefinition(
        UUID projectId,
        DefinitionSeed seed
    ) {
        Instant now = clock.instant();
        StoredEvaluatorDefinition initial = new StoredEvaluatorDefinition(
            projectId,
            seed.code(),
            seed.familyCode(),
            OwnershipKind.PACKAGED,
            seed.lifecycleState(),
            null,
            seed.label(),
            seed.description(),
            1,
            false,
            false,
            ACTOR,
            now,
            ACTOR,
            now,
            null,
            null,
            null
        );
        return definitions.find(projectId, seed.code())
            .switchIfEmpty(definitions.create(new CreateDefinitionCommand(
                initial,
                metadata(projectId, seed, now)
            )).onErrorResume(error -> definitions.find(
                projectId,
                seed.code()
            )))
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Evaluator seed definition was not persisted: "
                    + seed.code()
            )))
            .flatMap(definition -> requireCompatible(definition, seed));
    }

    private static Mono<StoredEvaluatorDefinition> requireCompatible(
        StoredEvaluatorDefinition definition,
        DefinitionSeed seed
    ) {
        if (!definition.familyCode().equals(seed.familyCode())
            || definition.ownership() != OwnershipKind.PACKAGED) {
            return Mono.error(new IllegalStateException(
                "Evaluator seed conflicts with stored definition: "
                    + seed.code()
            ));
        }
        return Mono.just(definition);
    }

    private Mono<Void> persistInitialPrompt(
        UUID projectId,
        PromptSeed seed
    ) {
        if (!seed.requiredReferenceTypes().isEmpty()
            || hasProjectReferences(seed.runtimeConfiguration())) {
            return invalidReferenceSet(seed.code());
        }
        List<EvaluatorPromptSlotLintIssue> lint = compiler
            .lint(seed.prompt());
        if (lint.stream().anyMatch(issue ->
            issue.severity() == IssueSeverity.ERROR)) {
            return Mono.error(new IllegalStateException(
                "Evaluator seed prompt is invalid: " + seed.code()
            ));
        }
        byte[] plaintext = compiler.encode(seed.prompt());
        String digest = compiler.digest(plaintext);
        Instant now = clock.instant();
        String requestFingerprint = hash(
            "push-evaluator-seed-v1\n" + projectId + "\n"
                + seed.code() + "\n" + digest + "\n"
                + seed.sourceTemplateVersionId()
        );
        ReserveEvaluatorPromptArtifactCommand command =
            new ReserveEvaluatorPromptArtifactCommand(
                projectId,
                seed.code(),
                seed.definition().familyCode(),
                seed.taskType(),
                1,
                null,
                digest,
                plaintext.length,
                UUID.randomUUID(),
                UUID.randomUUID(),
                ACTOR,
                now
            );
        Mono<Void> result = versions.reserve(command)
            .flatMap(reservation -> storeAndPublish(
                reservation,
                plaintext,
                seed.protection(),
                seed.modelConfiguration(),
                seed.runtimeConfiguration(),
                seed.sourceTemplateVersionId(),
                lint,
                requestFingerprint,
                now
            ).thenReturn(true))
            .switchIfEmpty(versions.findCurrent(
                projectId,
                seed.code()
            ).switchIfEmpty(Mono.error(new IllegalStateException(
                "Evaluator seed prompt was not persisted: "
                    + seed.code()
            ))).thenReturn(true))
            .then();
        return result.doFinally(ignored -> Arrays.fill(plaintext, (byte) 0));
    }

    private Mono<Void> reconcilePrompt(
        UUID projectId,
        PromptSeed seed,
        PushEvaluatorPromptVersionPort.StoredEvaluatorPromptDefinition
            definition,
        PushEvaluatorPromptVersionPort.StoredEvaluatorPromptVersion current
    ) {
        return successorRuntimeConfiguration(projectId, seed, current)
            .flatMap(runtimeConfiguration -> {
                if (current.sourceTemplateVersionId() == null) {
                    // A version without template lineage is an explicit
                    // project override. Reconciliation must never replace it
                    // implicitly, but its declared exact prerequisites still
                    // have to be complete before the definition stays active.
                    return Mono.empty();
                }
                if (seed.sourceTemplateVersionId().equals(
                    current.sourceTemplateVersionId()
                )) {
                    return current.production()
                        ? activateReconciledDefinition(
                            projectId,
                            seed,
                            current,
                            current.runtimeConfiguration(),
                            definition
                        )
                        : moveProductionLabel(current)
                            .flatMap(labels ->
                                activateReconciledDefinition(
                                    projectId,
                                    seed,
                                    current,
                                    current.runtimeConfiguration(),
                                    labels
                                ));
                }
                return persistSuccessorPrompt(
                    projectId,
                    seed,
                    definition,
                    current,
                    runtimeConfiguration
                );
            });
    }

    private Mono<Void> persistSuccessorPrompt(
        UUID projectId,
        PromptSeed seed,
        PushEvaluatorPromptVersionPort.StoredEvaluatorPromptDefinition
            definition,
        PushEvaluatorPromptVersionPort.StoredEvaluatorPromptVersion current,
        RuntimeConfiguration runtimeConfiguration
    ) {
        List<EvaluatorPromptSlotLintIssue> lint = compiler.lint(seed.prompt());
        if (lint.stream().anyMatch(issue ->
            issue.severity() == IssueSeverity.ERROR)) {
            return Mono.error(new IllegalStateException(
                "Evaluator seed successor prompt is invalid: " + seed.code()
            ));
        }
        byte[] plaintext = compiler.encode(seed.prompt());
        String digest = compiler.digest(plaintext);
        Instant now = clock.instant();
        String requestFingerprint = hash(
            "push-evaluator-seed-successor-v1\n"
                + projectId + "\n" + seed.code() + "\n"
                + current.evaluatorVersionId() + "\n"
                + digest + "\n"
                + seed.sourceTemplateVersionId()
        );
        ReserveEvaluatorPromptArtifactCommand command =
            new ReserveEvaluatorPromptArtifactCommand(
                projectId,
                seed.code(),
                seed.definition().familyCode(),
                seed.taskType(),
                definition.definitionRevision(),
                current.evaluatorVersionId(),
                digest,
                plaintext.length,
                UUID.randomUUID(),
                UUID.randomUUID(),
                ACTOR,
                now
            );
        return versions.reserve(command)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Evaluator seed successor reservation was not "
                    + "created: " + seed.code()
            )))
            .flatMap(reservation -> storeAndPublish(
                reservation,
                plaintext,
                seed.protection(),
                seed.modelConfiguration(),
                runtimeConfiguration,
                seed.sourceTemplateVersionId(),
                lint,
                requestFingerprint,
                now
            ))
            .flatMap(published -> moveProductionLabel(published)
                .flatMap(labels -> activateReconciledDefinition(
                    projectId,
                    seed,
                    published,
                    runtimeConfiguration,
                    labels
                )))
            .doFinally(ignored -> Arrays.fill(
                plaintext,
                (byte) 0
            ));
    }

    /**
     * Restores availability only after the exact reconciled v2 version is
     * both current and production. The definition is read again so its
     * expected revision includes a preceding V603 quarantine transition.
     */
    private Mono<Void> activateReconciledDefinition(
        UUID projectId,
        PromptSeed seed,
        PushEvaluatorPromptVersionPort.StoredEvaluatorPromptVersion version,
        RuntimeConfiguration runtimeConfiguration,
        PushEvaluatorPromptVersionPort.StoredEvaluatorPromptDefinition labels
    ) {
        if (seed.requiredReferenceTypes().isEmpty()
            || !RuntimeConfiguration.NUMERIC_VERSION.equals(
                runtimeConfiguration.configurationVersion()
            )
            || runtimeConfiguration.mechanism() != ExecutionMechanism.LLM
            || !version.evaluatorVersionId().equals(
                labels.currentVersionId()
            )
            || !version.evaluatorVersionId().equals(
                labels.productionVersionId()
            )) {
            return Mono.empty();
        }
        return definitions.find(projectId, seed.code())
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Reconciled evaluator definition is missing: "
                    + seed.code()
            )))
            .flatMap(definition -> {
                if (definition.lifecycleState() == LifecycleState.ACTIVE) {
                    return Mono.empty();
                }
                if (definition.lifecycleState() != LifecycleState.DRAFT) {
                    return Mono.empty();
                }
                Instant now = clock.instant();
                return definitions.activate(new ActivateDefinitionCommand(
                        projectId,
                        seed.code(),
                        definition.definitionRevision(),
                        version.evaluatorVersionId(),
                        activationMetadata(
                            projectId,
                            seed,
                            definition.definitionRevision(),
                            version.evaluatorVersionId(),
                            now
                        )
                    ))
                    .then()
                    .onErrorResume(error -> activationAlreadyCompleted(
                        projectId,
                        seed.code(),
                        version.evaluatorVersionId(),
                        error
                    ));
            });
    }

    private Mono<Void> activationAlreadyCompleted(
        UUID projectId,
        String evaluatorCode,
        UUID evaluatorVersionId,
        Throwable activationError
    ) {
        return Mono.zip(
                definitions.find(projectId, evaluatorCode),
                versions.findDefinition(projectId, evaluatorCode)
            )
            .filter(state -> state.getT1().lifecycleState()
                == LifecycleState.ACTIVE
                && evaluatorVersionId.equals(
                    state.getT2().currentVersionId()
                )
                && evaluatorVersionId.equals(
                    state.getT2().productionVersionId()
                ))
            .switchIfEmpty(Mono.error(activationError))
            .then();
    }

    /**
     * Carries project-owned dictionary pins forward without ever resolving a
     * current/latest dictionary implicitly.  A successor is unsafe unless the
     * current version contains one required, exact and still-published pin for
     * every reference type declared by the source template.  The template
     * metadata is authoritative; neither the current runtime nor a latest
     * dictionary lookup may add an undeclared type.
     */
    private Mono<RuntimeConfiguration> successorRuntimeConfiguration(
        UUID projectId,
        PromptSeed seed,
        PushEvaluatorPromptVersionPort.StoredEvaluatorPromptVersion current
    ) {
        RuntimeConfiguration currentRuntime = Objects.requireNonNull(
            current.runtimeConfiguration(),
            "current runtimeConfiguration"
        );
        if (hasProjectReferences(seed.runtimeConfiguration())) {
            return invalidReferenceSet(seed.code());
        }
        List<InputVariable> currentReferences = currentRuntime.inputs()
            .stream()
            .filter(input -> input.source() == InputSource.PROJECT_REFERENCE)
            .toList();
        Set<ReferenceType> requiredTypes = seed.requiredReferenceTypes();
        Set<ReferenceType> currentTypes = new HashSet<>();
        for (InputVariable reference : currentReferences) {
            if (!reference.required()
                || !currentTypes.add(reference.referenceType())) {
                return invalidReferenceSet(seed.code());
            }
        }
        if (currentReferences.size() != requiredTypes.size()
            || !currentTypes.equals(requiredTypes)) {
            return invalidReferenceSet(seed.code());
        }
        if (requiredTypes.isEmpty()) {
            return Mono.just(seed.runtimeConfiguration());
        }
        return Flux.fromIterable(currentReferences)
            .concatMap(reference -> dictionaries.findPublished(
                    projectId,
                    reference.referenceType(),
                    reference.referenceVersionId()
                )
                .onErrorMap(error -> referenceUnavailable(
                    seed.code(),
                    error
                ))
                .switchIfEmpty(invalidReferenceSet(seed.code()))
                .flatMap(version -> exactPublishedReference(
                    projectId,
                    seed.code(),
                    reference,
                    version
                )))
            .collectList()
            .flatMap(references -> {
                Set<ReferenceType> publishedTypes = new HashSet<>();
                references.forEach(reference -> publishedTypes.add(
                    reference.referenceType()
                ));
                if (references.size() != requiredTypes.size()
                    || !publishedTypes.equals(requiredTypes)) {
                    return invalidReferenceSet(seed.code());
                }
                List<InputVariable> inputs = new ArrayList<>(
                    seed.runtimeConfiguration().inputs()
                );
                inputs.addAll(references);
                RuntimeConfiguration source = seed.runtimeConfiguration();
                return Mono.just(new RuntimeConfiguration(
                    source.configurationVersion(),
                    source.mechanism(),
                    inputs,
                    source.output(),
                    source.failureAction(),
                    source.applicabilityPolicy()
                ));
            });
    }

    private static boolean hasProjectReferences(
        RuntimeConfiguration runtimeConfiguration
    ) {
        return runtimeConfiguration.inputs().stream().anyMatch(input ->
            input.source() == InputSource.PROJECT_REFERENCE);
    }

    private static Mono<InputVariable> exactPublishedReference(
        UUID projectId,
        String evaluatorCode,
        InputVariable input,
        PublishedProjectDictionaryVersion version
    ) {
        if (!projectId.equals(version.projectId())
            || !input.referenceVersionId().equals(version.id())
            || input.referenceType() != version.type()
            || version.status() != VersionStatus.PUBLISHED) {
            return invalidReferenceSet(evaluatorCode);
        }
        return Mono.just(input);
    }

    private static <T> Mono<T> invalidReferenceSet(
        String evaluatorCode
    ) {
        return Mono.error(new RequiredReferencesUnavailable(
            "Evaluator seed successor exact project references are "
                + "incomplete or invalid: " + evaluatorCode
        ));
    }

    private static RequiredReferencesUnavailable referenceUnavailable(
        String evaluatorCode,
        Throwable cause
    ) {
        if (cause instanceof RequiredReferencesUnavailable unavailable) {
            return unavailable;
        }
        return new RequiredReferencesUnavailable(
            "Evaluator seed successor exact project references could not "
                + "be read: " + evaluatorCode,
            cause
        );
    }

    private Mono<Void> makeDraft(
        UUID projectId,
        PromptSeed seed,
        StoredEvaluatorDefinition definition
    ) {
        if (definition.lifecycleState() != LifecycleState.ACTIVE) {
            return Mono.empty();
        }
        Instant now = clock.instant();
        MutationMetadata metadata = availabilityMetadata(
            projectId,
            seed,
            definition.definitionRevision(),
            now
        );
        return definitions.makeDraft(new MakeDraftDefinitionCommand(
                projectId,
                seed.code(),
                definition.definitionRevision(),
                metadata
            ))
            .then()
            .onErrorResume(error -> definitions.find(projectId, seed.code())
                .filter(current -> current.lifecycleState()
                    == LifecycleState.DRAFT)
                .switchIfEmpty(Mono.error(error))
                .then());
    }

    private Mono<PushEvaluatorPromptVersionPort
        .StoredEvaluatorPromptDefinition> moveProductionLabel(
        PushEvaluatorPromptVersionPort.StoredEvaluatorPromptVersion version
    ) {
        return versions.moveProductionLabel(
            new PushEvaluatorPromptVersionPort
                .MoveEvaluatorPromptProductionLabelCommand(
                version.projectId(),
                version.evaluatorCode(),
                version.definitionRevision(),
                version.evaluatorVersionId(),
                ACTOR,
                clock.instant()
            )
        ).switchIfEmpty(Mono.error(new IllegalStateException(
            "Evaluator seed production label was not moved: "
                + version.evaluatorCode()
        )));
    }

    private Mono<PushEvaluatorPromptVersionPort.StoredEvaluatorPromptVersion>
    storeAndPublish(
        EvaluatorPromptArtifactReservation reservation,
        byte[] plaintext,
        PromptProtection protection,
        ModelConfiguration modelConfiguration,
        RuntimeConfiguration runtimeConfiguration,
        UUID sourceTemplateVersionId,
        List<EvaluatorPromptSlotLintIssue> lint,
        String requestFingerprint,
        Instant now
    ) {
        return artifacts.store(reservation.coordinate(), plaintext)
            .onErrorResume(error -> failReservation(reservation)
                .then(Mono.error(error)))
            .flatMap(stored -> versions.publish(
                new PublishEvaluatorPromptVersionCommand(
                    reservation,
                    stored,
                    protection,
                    lint,
                    new ModelBinding(
                        ModelBindingMode.PROJECT_DEFAULT,
                        null,
                        protection.modelBindingVersion()
                    ),
                    modelConfiguration,
                    runtimeConfiguration,
                    sourceTemplateVersionId,
                    ACTOR,
                    now,
                    hash("idempotency\n" + requestFingerprint),
                    requestFingerprint
                )
            ).onErrorResume(error -> artifacts.delete(
                    reservation.coordinate(),
                    stored
                )
                .onErrorResume(ignored -> Mono.empty())
                .then(failReservation(reservation))
                .then(Mono.error(error))))
            ;
    }

    private Mono<Void> failReservation(
        EvaluatorPromptArtifactReservation reservation
    ) {
        return versions.failReservation(
                reservation.projectId(),
                reservation.reservationToken(),
                clock.instant()
            )
            .onErrorResume(ignored -> Mono.empty());
    }

    private PromptSeed configurableSeed(StoredTemplateVersion template) {
        var presentation = template.definition();
        Set<ReferenceType> requiredReferenceTypes = template.content()
            .requiredReferenceTypes();
        DefinitionSeed definition = new DefinitionSeed(
            presentation.evaluatorCode(),
            presentation.familyCode(),
            presentation.label(),
            presentation.description(),
            requiredReferenceTypes.isEmpty()
                ? presentation.lifecycleState()
                : LifecycleState.DRAFT,
            hash(template.versionId() + "\n"
                + template.contentDigest() + "\n"
                + template.promptDigest())
        );
        return new PromptSeed(
            definition,
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            template.compiledPrompt(),
            compiler.protection(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
            ),
            template.modelConfiguration(),
            template.runtimeConfiguration(),
            requiredReferenceTypes,
            template.versionId()
        );
    }

    private static DefinitionSeed definitionSeed(
        PushPackagedEvaluatorRegistry.SystemDefinition system
    ) {
        return new DefinitionSeed(
            system.evaluatorCode(),
            system.familyCode(),
            system.label(),
            system.description(),
            LifecycleState.ACTIVE,
            system.definitionDigest()
        );
    }

    private static MutationMetadata metadata(
        UUID projectId,
        DefinitionSeed seed,
        Instant now
    ) {
        String identity = projectId + "\n" + seed.code() + "\n"
            + seed.lifecycleState().name() + "\n" + seed.sourceDigest();
        return new MutationMetadata(
            UUID.randomUUID(),
            UUID.randomUUID(),
            ACTOR,
            now,
            hash("definition-idempotency\n" + identity),
            hash("definition-request\n" + identity),
            "INITIAL_EVALUATOR_SEED"
        );
    }

    private static MutationMetadata availabilityMetadata(
        UUID projectId,
        PromptSeed seed,
        long definitionRevision,
        Instant now
    ) {
        String identity = projectId + "\n" + seed.code() + "\n"
            + definitionRevision + "\n" + seed.sourceTemplateVersionId();
        return new MutationMetadata(
            UUID.randomUUID(),
            UUID.randomUUID(),
            ACTOR,
            now,
            hash("reference-availability-idempotency\n" + identity),
            hash("reference-availability-request\n" + identity),
            "REQUIRED_PROJECT_REFERENCES_UNAVAILABLE"
        );
    }

    private static MutationMetadata activationMetadata(
        UUID projectId,
        PromptSeed seed,
        long definitionRevision,
        UUID evaluatorVersionId,
        Instant now
    ) {
        String identity = projectId + "\n" + seed.code() + "\n"
            + definitionRevision + "\n" + evaluatorVersionId + "\n"
            + seed.sourceTemplateVersionId();
        return new MutationMetadata(
            UUID.randomUUID(),
            UUID.randomUUID(),
            ACTOR,
            now,
            hash("reference-reconciled-idempotency\n" + identity),
            hash("reference-reconciled-request\n" + identity),
            "REQUIRED_PROJECT_REFERENCES_RECONCILED"
        );
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(
                    value.getBytes(StandardCharsets.UTF_8)
                )
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not hash evaluator seed",
                error
            );
        }
    }

    private record DefinitionSeed(
        String code,
        String familyCode,
        String label,
        String description,
        LifecycleState lifecycleState,
        String sourceDigest
    ) {
        private DefinitionSeed {
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(familyCode, "familyCode");
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(description, "description");
            Objects.requireNonNull(lifecycleState, "lifecycleState");
            Objects.requireNonNull(sourceDigest, "sourceDigest");
        }
    }

    private record PromptSeed(
        DefinitionSeed definition,
        SemanticTaskType taskType,
        String prompt,
        PromptProtection protection,
        ModelConfiguration modelConfiguration,
        RuntimeConfiguration runtimeConfiguration,
        Set<ReferenceType> requiredReferenceTypes,
        UUID sourceTemplateVersionId
    ) {
        private PromptSeed {
            Objects.requireNonNull(definition, "definition");
            Objects.requireNonNull(taskType, "taskType");
            Objects.requireNonNull(prompt, "prompt");
            Objects.requireNonNull(protection, "protection");
            Objects.requireNonNull(modelConfiguration, "modelConfiguration");
            Objects.requireNonNull(
                runtimeConfiguration,
                "runtimeConfiguration"
            );
            requiredReferenceTypes = Set.copyOf(Objects.requireNonNull(
                requiredReferenceTypes,
                "requiredReferenceTypes"
            ));
            Objects.requireNonNull(
                sourceTemplateVersionId,
                "sourceTemplateVersionId"
            );
        }

        private String code() {
            return definition.code();
        }
    }

    private static final class RequiredReferencesUnavailable
        extends IllegalStateException {

        private RequiredReferencesUnavailable(String message) {
            super(message);
        }

        private RequiredReferencesUnavailable(
            String message,
            Throwable cause
        ) {
            super(message, cause);
        }
    }
}
