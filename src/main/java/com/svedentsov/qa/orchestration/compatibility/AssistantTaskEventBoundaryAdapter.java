package com.svedentsov.qa.orchestration.compatibility;

import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantErrorCode;
import com.svedentsov.qa.assistant.contract.AssistantTaskEventPort;
import com.svedentsov.qa.orchestration.OrchestrationErrorFactory;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.adapter.JdkFlowAdapter;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Flow;

/** Keeps task event storage internal while exposing only neutral events to outer features. */
@Component
@RequiredArgsConstructor
public class AssistantTaskEventBoundaryAdapter implements AssistantTaskEventPort {

    private final TaskLifecycleService taskLifecycleService;

    @Override
    public void emit(UUID taskId, AssistantStreamEvent event) {
        taskLifecycleService.emitEvent(taskId, UniversalAssistantContractMapper.toUniversalResponse(event));
    }

    @Override
    public Optional<Flow.Publisher<AssistantStreamEvent>> stream(UUID taskId) {
        return taskLifecycleService.getTaskStream(taskId)
                .map(events -> events.map(UniversalAssistantContractMapper::toStreamEvent))
                .map(JdkFlowAdapter::publisherToFlowPublisher);
    }

    @Override
    public AssistantStreamEvent.Error error(AssistantErrorCode code, String safeMessage) {
        return (AssistantStreamEvent.Error) UniversalAssistantContractMapper.toStreamEvent(
                OrchestrationErrorFactory.of(code, safeMessage));
    }

    @Override
    public AssistantStreamEvent.Error error(Throwable failure) {
        return (AssistantStreamEvent.Error) UniversalAssistantContractMapper.toStreamEvent(
                OrchestrationErrorFactory.from(failure));
    }
}
