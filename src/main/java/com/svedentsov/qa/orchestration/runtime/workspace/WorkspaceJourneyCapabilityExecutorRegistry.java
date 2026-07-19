package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Availability;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Binding;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Command;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Executor;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Result;
import com.svedentsov.qa.orchestration.runtime.workspace.route.RequiredCapability;
import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceJourney;
import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCapabilities;
import com.svedentsov.qa.orchestration.runtime.workspace.route.WorkspaceRouteCatalog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import static com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionHandler.Disposition.NOT_EVALUATED;

/** Closed registry used by both J8 preflight and durable task execution. */
@Component
final class WorkspaceJourneyCapabilityExecutorRegistry implements Availability {

    private final WorkspaceRouteCatalog routeCatalog;
    private final Map<String, Executor> executors;

    @Autowired
    WorkspaceJourneyCapabilityExecutorRegistry(
            WorkspaceRouteCatalog routeCatalog,
            List<Executor> executors
    ) {
        this.routeCatalog = Objects.requireNonNull(routeCatalog, "routeCatalog");
        this.executors = index(executors);
    }

    WorkspaceJourneyCapabilityExecutorRegistry(List<Executor> executors) {
        this(new WorkspaceRouteCatalog(), executors);
    }

    @Override
    public Mono<Void> requireExecutable(WorkspaceJourney journey) {
        return Flux.fromIterable(routeCatalog.required(Objects.requireNonNull(journey, "journey")).steps())
                .concatMap(step -> Flux.fromIterable(step.requiredCapabilities()))
                .concatMap(capability -> find(capability)
                        .<Mono<Void>>map(ignored -> Mono.empty())
                        .orElseGet(() -> Mono.error(unavailable(capability))))
                .then();
    }

    Mono<Result> execute(Command command) {
        Command value = Objects.requireNonNull(command, "command");
        Executor executor = find(value.binding())
                .orElseThrow(() -> unavailable(value.binding().capabilityId()));
        Mono<Result> execution = executor.execute(value);
        if (execution == null) {
            return Mono.error(new WorkspaceJourneyCapabilityUnavailableException(
                    value.binding().capabilityId(),
                    WorkspaceJourneyCapabilityDependencyCatalog.missingDependencyCode(
                            value.binding().capabilityId()),
                    NOT_EVALUATED));
        }
        return execution.switchIfEmpty(Mono.error(new WorkspaceJourneyCapabilityUnavailableException(
                value.binding().capabilityId(),
                "WORKSPACE_JOURNEY_EXECUTOR_EMPTY_RESULT",
                NOT_EVALUATED)));
    }

    Optional<Executor> find(Binding binding) {
        return Optional.ofNullable(executors.get(key(
                binding.capabilityId(), binding.capabilityVersion())));
    }

    Optional<Executor> find(RequiredCapability capability) {
        return Optional.ofNullable(executors.get(key(capability.id(), capability.version())));
    }

    private Map<String, Executor> index(List<Executor> values) {
        Map<String, Executor> result = new LinkedHashMap<>();
        for (Executor executor : values == null ? List.<Executor>of() : values) {
            Binding binding = Objects.requireNonNull(executor, "executor").binding();
            RequiredCapability known = WorkspaceRouteCapabilities.find(binding.capabilityId())
                    .filter(capability -> capability.version() == binding.capabilityVersion())
                    .filter(capability -> capability.type() == binding.capabilityType())
                    .orElseThrow(() -> new IllegalStateException(
                            "WORKSPACE_JOURNEY_EXECUTOR_BINDING_UNKNOWN:" + binding.capabilityId()));
            String key = key(known.id(), known.version());
            if (result.put(key, executor) != null) {
                throw new IllegalStateException(
                        "WORKSPACE_JOURNEY_EXECUTOR_BINDING_DUPLICATE:" + binding.capabilityId());
            }
        }
        return Map.copyOf(result);
    }

    private WorkspaceJourneyCapabilityUnavailableException unavailable(RequiredCapability capability) {
        return unavailable(capability.id());
    }

    private WorkspaceJourneyCapabilityUnavailableException unavailable(String capabilityId) {
        return new WorkspaceJourneyCapabilityUnavailableException(
                capabilityId,
                WorkspaceJourneyCapabilityDependencyCatalog.missingDependencyCode(capabilityId),
                NOT_EVALUATED);
    }

    private String key(String capabilityId, int version) {
        return capabilityId + "@" + version;
    }
}
