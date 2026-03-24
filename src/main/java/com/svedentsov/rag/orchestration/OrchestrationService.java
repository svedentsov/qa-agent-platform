package com.svedentsov.rag.orchestration;

import com.svedentsov.rag.orchestration.dto.UniversalRequest;
import com.svedentsov.rag.orchestration.dto.UniversalResponse;
import com.svedentsov.rag.shared.task.TaskSubmissionResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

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
