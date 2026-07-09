package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.shared.task.TaskSubmissionResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Описывает вложенный компонент Orchestration Service, используемый в контуре универсального агентского workflow.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrchestrationService {

    private final UniversalFacade universalFacade;

    public Mono<TaskSubmissionResponse> processAsync(UniversalRequest request) {
        return universalFacade.processAsync(request);
    }

    public Flux<UniversalResponse> processStream(UniversalRequest request) {
        return universalFacade.processStream(request);
    }
}
