package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.OfficialTestRunGateway;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.*;

/** Official reads are backed by immutable server captures; starts require an explicit later selection. */
@Component
public final class PlatformCapturedOfficialTestRunGateway implements OfficialTestRunGateway {

    private final J3RunContextRepository captures;
    private final J3JourneyPauseCoordinator pauses;

    public PlatformCapturedOfficialTestRunGateway(
            J3RunContextRepository captures,
            J3JourneyPauseCoordinator pauses
    ) {
        this.captures = Objects.requireNonNull(captures, "captures");
        this.pauses = Objects.requireNonNull(pauses, "pauses");
    }

    @Override
    public Mono<AuthoritativeRun> fetchOfficial(RunLocator locator) {
        RunLocator exact = Objects.requireNonNull(locator, "locator");
        if (J3JourneyPauseContracts.SELECTED_RUN_PROVIDER.equals(exact.provider())) {
            return pauses.officialSelected(selectedHandleId(exact));
        }
        return captures.findOfficial(exact);
    }

    @Override
    public Mono<RunStartHandle> startReproduction(RunStartRequest request) {
        return selected(request, J3JourneyPauseContracts.Phase.REPRODUCTION);
    }

    @Override
    public Mono<RunStartHandle> startRetest(RunStartRequest request) {
        return selected(request, J3JourneyPauseContracts.Phase.RETEST);
    }

    private Mono<RunStartHandle> selected(
            RunStartRequest request,
            J3JourneyPauseContracts.Phase phase
    ) {
        RunStartRequest exact = Objects.requireNonNull(request, "request");
        return pauses.createSelectedHandle(exact, phase).map(handle -> new RunStartHandle(
                new RunLocator(
                        J3JourneyPauseContracts.SELECTED_RUN_PROVIDER,
                        exact.binding().scopeHash(), "completed-test-runs",
                        handle.handleId().toString(), 1),
                exact.binding().bindingHash(), handle.acceptedAt()));
    }

    private UUID selectedHandleId(RunLocator locator) {
        try {
            return UUID.fromString(locator.externalRunId());
        } catch (IllegalArgumentException error) {
            throw new SecurityException("J3_SELECTED_RUN_HANDLE_ID_INVALID", error);
        }
    }
}
