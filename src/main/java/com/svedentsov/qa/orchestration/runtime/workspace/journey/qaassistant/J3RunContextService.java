package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3RunContextContracts.*;

@Service
public final class J3RunContextService {

    private final J3OfficialRunSource source;
    private final J3RunContextRepository repository;
    private final SecurityContextAccessor securityContext;
    private final OrchestrationIdSource ids;
    private final ObjectMapper mapper;

    public J3RunContextService(
            J3OfficialRunSource source,
            J3RunContextRepository repository,
            SecurityContextAccessor securityContext,
            OrchestrationIdSource ids,
            ObjectMapper mapper
    ) {
        this.source = Objects.requireNonNull(source, "source");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.securityContext = Objects.requireNonNull(securityContext, "securityContext");
        this.ids = Objects.requireNonNull(ids, "ids");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
    }

    public Flux<OfficialRunOption> list(AssistantScope scope) {
        return source.list(Objects.requireNonNull(scope, "scope"));
    }

    public Mono<CaptureView> create(
            AssistantScope scope,
            String runRef,
            String idempotencyKey
    ) {
        AssistantScope exact = Objects.requireNonNull(scope, "scope");
        UUID sourceRunId = J3RunContextContracts.runId(runRef);
        return Mono.zip(source.read(exact, sourceRunId), trustedActor())
                .flatMap(tuple -> {
                    SourceRun selected = tuple.getT1();
                    UUID captureId = ids.next("j3-run-context-capture");
                    var locator = selected.authoritativeRun().locator();
                    var captureLocator = new com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.RunLocator(
                            PROVIDER, locator.project(), locator.pipeline(), captureId.toString(), locator.attempt());
                    var original = selected.authoritativeRun();
                    var captured = new com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.AuthoritativeRun(
                            captureLocator, original.binding(), original.executedTestIds(),
                            original.observations(), original.outcome(), original.exitCode(),
                            original.resultDigest(), original.evidence(), original.startedAt(),
                            original.finishedAt(), original.fetchedAt());
                    SourceRun exactSource = new SourceRun(
                            selected.option(), selected.sourceRunId(), selected.sourceDigest(), captured);
                    return repository.create(new CreateCommand(
                            captureId, ids.next("j3-run-context-run"),
                            ids.next("j3-run-context-step"), ids.next("j3-run-context-task"),
                            ids.next("j3-run-context-artifact"), ids.next("j3-run-context-receipt"),
                            ids.next("j3-run-context-evidence"), exact, exactSource,
                            payload(captured), tuple.getT2(), idempotencyKey));
                });
    }

    public Mono<CaptureView> find(AssistantScope scope, UUID captureId) {
        return repository.find(Objects.requireNonNull(scope, "scope"),
                Objects.requireNonNull(captureId, "captureId"));
    }

    private String payload(Object authoritativeRun) {
        try {
            return mapper.writeValueAsString(Map.of(
                    "schemaVersion", ARTIFACT_SCHEMA,
                    "authoritativeRun", authoritativeRun));
        } catch (Exception error) {
            throw new IllegalStateException("J3_RUN_CONTEXT_PAYLOAD_INVALID", error);
        }
    }

    private Mono<String> trustedActor() {
        return securityContext.getCurrentTrustedIdentity()
                .flatMap(identity -> {
                    String actor = hasText(identity.userId()) ? identity.userId() : identity.username();
                    return hasText(actor) ? Mono.just(actor.strip()) : Mono.empty();
                })
                .switchIfEmpty(Mono.error(new SecurityException(
                        "QA_ASSISTANT_TRUSTED_J3_CONTEXT_ACTOR_REQUIRED")));
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
