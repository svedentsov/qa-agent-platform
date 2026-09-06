package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushSemanticLlmRequestSecurityGuard.SecuredRequest;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderPort;
import com.svedentsov.qa.pushquality.application.PushSemanticProviderRequestBody;
import com.svedentsov.qa.pushquality.application.PushSemanticTransportSnapshot;
import com.svedentsov.qa.pushquality.infrastructure.PushSemanticProviderConfiguration.PushSemanticProviderSettings;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeoutException;

/**
 * Calls Ollama's raw non-streaming chat endpoint without passing through a
 * generic client that could discard response side-channel fields.
 */
@Component
public final class HttpPushSemanticProviderAdapter
    implements PushSemanticProviderPort {

    private static final String PROVIDER_NAME = "OLLAMA";

    private final WebClient client;
    private final PushSemanticProviderSettings settings;
    private final PushSemanticTransportSnapshot transportSnapshot;

    public HttpPushSemanticProviderAdapter(
        @Qualifier("pushSemanticProviderWebClient")
        WebClient client,
        PushSemanticProviderSettings settings
    ) {
        this.client = Objects.requireNonNull(client, "client");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.transportSnapshot = new PushSemanticTransportSnapshot(
            PushSemanticTransportSnapshot.VERSION, PushSemanticProviderConfiguration.TRANSPORT_VERSION,
            settings.responseTimeout().toNanos(), PushSemanticProviderConfiguration.CONNECT_TIMEOUT_MILLIS,
            settings.maxResponseBytes(), null
        );
    }

    @Override
    public Mono<String> execute(SecuredRequest request) {
        Objects.requireNonNull(request, "request");
        Map<String, Object> body = PushSemanticProviderRequestBody.from(
            request
        );
        return client.post()
            .uri("/api/chat")
            .contentType(MediaType.APPLICATION_JSON)
            .accept(MediaType.APPLICATION_JSON)
            .bodyValue(body)
            .exchangeToMono(response -> {
                if (!response.statusCode().is2xxSuccessful()) {
                    return response.releaseBody()
                        .then(Mono.error(failed(
                            Failure.HTTP_ERROR,
                            null
                        )));
                }
                long contentLength = response.headers()
                    .contentLength()
                    .orElse(-1L);
                if (contentLength
                    > settings.maxResponseBytes()) {
                    return response.releaseBody()
                        .then(Mono.error(failed(
                            Failure.RESPONSE_TOO_LARGE,
                            null
                        )));
                }
                return response.bodyToMono(String.class);
            })
            .timeout(settings.responseTimeout())
            .switchIfEmpty(Mono.error(failed(
                Failure.UNAVAILABLE,
                null
            )))
            .onErrorMap(
                TimeoutException.class,
                error -> failed(Failure.TIMEOUT, error)
            )
            .onErrorMap(
                DataBufferLimitException.class,
                error -> failed(
                    Failure.RESPONSE_TOO_LARGE,
                    error
                )
            )
            .onErrorMap(
                error -> !(error
                    instanceof ProviderCallException),
                error -> failed(Failure.UNAVAILABLE, error)
            );
    }

    @Override
    public String providerName() {
        return PROVIDER_NAME;
    }

    @Override
    public PushSemanticTransportSnapshot transportSnapshot() {
        return transportSnapshot;
    }

    private static ProviderCallException failed(
        Failure failure,
        Throwable cause
    ) {
        return new ProviderCallException(failure, cause);
    }
}
