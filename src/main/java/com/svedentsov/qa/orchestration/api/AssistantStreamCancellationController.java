package com.svedentsov.qa.orchestration.api;

import com.svedentsov.qa.orchestration.stream.AssistantEventStreamService;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/orchestrator")
@RequiredArgsConstructor
public class AssistantStreamCancellationController {

    private final AssistantEventStreamService assistantEventStreamService;
    private final SecurityContextAccessor securityContextAccessor;

    @PostMapping("/ask-stream/cancel")
    public Mono<ResponseEntity<Void>> cancel(@Valid @RequestBody CancellationRequest request) {
        return securityContextAccessor.getCurrentTrustedIdentity()
                .switchIfEmpty(Mono.error(new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED,
                        "Trusted identity is required"
                )))
                .flatMap(identity -> assistantEventStreamService.cancel(
                        request.clientTurnId(),
                        request.sessionId(),
                        identity
                ))
                .thenReturn(ResponseEntity.noContent().build());
    }

    public record CancellationRequest(
            @NotNull UUID clientTurnId,
            @NotNull UUID sessionId
    ) {
    }
}
