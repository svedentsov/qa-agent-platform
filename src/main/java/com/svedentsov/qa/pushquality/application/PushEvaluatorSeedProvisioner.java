package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .CreateDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .MutationMetadata;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .StoredEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .EvaluatorPromptArtifactReservation;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .PublishEvaluatorPromptVersionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .ReserveEvaluatorPromptArtifactCommand;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .OwnershipKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelBindingMode;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .IssueSeverity;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptProtection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptLintContracts
        .EvaluatorPromptSlotLintIssue;
import com.svedentsov.qa.pushquality.domain.PushSemanticRulePromptCardContracts
        .RulePromptCardV1;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Copies the shipped seed into ordinary project storage.
 *
 * <p>The registries used here are import sources only. Catalog reads and model
 * execution never consult them as a fallback: both consume the definition and
 * the exact prompt version persisted by this component.</p>
 */
@Component
public final class PushEvaluatorSeedProvisioner {

    private static final String ACTOR = "push-evaluator-seed";

    private final PushSemanticRulePromptCardRegistry promptCards;
    private final PushEvaluatorSeedCatalog seedCatalog;
    private final PushEvaluatorDefinitionPort definitions;
    private final PushEvaluatorPromptVersionPort versions;
    private final PushEvaluatorPromptArtifactPort artifacts;
    private final PushEvaluatorPromptCompiler compiler;
    private final Clock clock;
    private final ConcurrentHashMap<UUID, Mono<Void>> projects =
            new ConcurrentHashMap<>();

    public PushEvaluatorSeedProvisioner(
            PushSemanticRulePromptCardRegistry promptCards,
            PushEvaluatorSeedCatalog seedCatalog,
            PushEvaluatorDefinitionPort definitions,
            PushEvaluatorPromptVersionPort versions,
            PushEvaluatorPromptArtifactPort artifacts,
            PushEvaluatorPromptCompiler compiler,
            Clock clock
    ) {
        this.promptCards = Objects.requireNonNull(promptCards, "promptCards");
        this.seedCatalog = Objects.requireNonNull(
                seedCatalog,
                "seedCatalog"
        );
        this.definitions = Objects.requireNonNull(definitions, "definitions");
        this.versions = Objects.requireNonNull(versions, "versions");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.compiler = Objects.requireNonNull(compiler, "compiler");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** Materializes all initial definitions and prompt v1 records once. */
    public Mono<Void> ensure(UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        return projects.computeIfAbsent(projectId, ignored -> Flux.concat(
                        Flux.fromIterable(promptCards.all())
                                .concatMap(card -> ensurePrompt(
                                        projectId,
                                        configurableSeed(card)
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
                .then(versions.findDefinition(projectId, seed.code())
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
                                    .then();
                        }).thenReturn(true))
                        .switchIfEmpty(persistInitialPrompt(
                                projectId,
                                seed
                        ).thenReturn(true))
                        .then());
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
                || definition.ownership() != OwnershipKind.PACKAGED
                || definition.lifecycleState() != seed.lifecycleState()) {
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
                        + seed.code() + "\n" + digest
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

    private Mono<Void> storeAndPublish(
            EvaluatorPromptArtifactReservation reservation,
            byte[] plaintext,
            PromptProtection protection,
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
                                ModelConfiguration.DEFAULT,
                                RuntimeConfiguration.DEFAULT_LLM,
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
                .then();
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

    private PromptSeed configurableSeed(RulePromptCardV1 card) {
        var presentation = seedCatalog.require(
                card.evaluatorCode()
        );
        DefinitionSeed definition = new DefinitionSeed(
                card.evaluatorCode(),
                card.family().name(),
                presentation.label(),
                presentation.description(),
                presentation.lifecycleState(),
                card.cardDigest()
        );
        return new PromptSeed(
                definition,
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                evaluatorPromptTemplate(card),
                compiler.protection(
                        SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
                )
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

    /**
     * Converts the shipped card into the first visible stored prompt. Runtime
     * services never add evaluator-code-specific instructions afterwards.
     */
    private static String evaluatorPromptTemplate(RulePromptCardV1 card) {
        return """
                Выполни только проверку %s.

                Цель проверки:
                %s

                Считай нарушением:
                %s

                Считай соответствием:
                %s

                Не применяй проверку к следующим случаям:
                %s

                Учитывай исключения:
                %s

                Необходимый контекст:
                %s

                Если обязательного контекста не хватает: %s

                Не додумывай отсутствующие сведения. Для каждого нарушения
                приводи точный фрагмент из заголовка или текста сообщения.
                Верни только результат в формате, заданном платформой.

                Примеры решений:
                %s
                """.formatted(
                card.evaluatorCode(),
                card.objective(),
                bullets(card.violationCriteria()),
                bullets(card.compliantCriteria()),
                bullets(card.exclusions()),
                bullets(card.exceptions()),
                bullets(card.requiredContext()),
                card.missingContextOutcome().name(),
                examples(card.examples())
        ).strip();
    }

    private static String bullets(List<String> values) {
        if (values == null || values.isEmpty()) {
            return "— Нет.";
        }
        return values.stream()
                .map(value -> "— " + value)
                .collect(java.util.stream.Collectors.joining("\n"));
    }

    private static String examples(
            List<com.svedentsov.qa.pushquality.domain
                    .PushSemanticRulePromptCardContracts
                    .RulePromptExampleV1> values
    ) {
        if (values == null || values.isEmpty()) {
            return "— Нет.";
        }
        return values.stream()
                .map(example -> {
                    String evidence = example.expectedEvidence().isEmpty()
                            ? ""
                            : "\n  Точный фрагмент: \""
                            + example.expectedEvidence().getFirst()
                            .exactExcerpt() + "\".";
                    return "— " + example.kind().name()
                            + "\n  Заголовок: \""
                            + example.syntheticInput().title()
                            + "\".\n  Текст: \""
                            + example.syntheticInput().description()
                            + "\".\n  Ожидаемый результат: "
                            + example.expectedOutcome().name() + "."
                            + evidence;
                })
                .collect(java.util.stream.Collectors.joining("\n"));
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
            PromptProtection protection
    ) {
        private PromptSeed {
            Objects.requireNonNull(definition, "definition");
            Objects.requireNonNull(taskType, "taskType");
            Objects.requireNonNull(prompt, "prompt");
            Objects.requireNonNull(protection, "protection");
        }

        private String code() {
            return definition.code();
        }
    }
}
