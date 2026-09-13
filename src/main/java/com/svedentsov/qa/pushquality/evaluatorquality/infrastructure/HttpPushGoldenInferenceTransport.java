package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferenceProtocol;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferenceTransport;
import io.netty.channel.ChannelOption;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;

import java.net.URI;
import java.time.Duration;
import java.util.Set;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;

/** Calls the configured local model directly from Java, preserving exact request/response bytes. */
@Component
public final class HttpPushGoldenInferenceTransport implements PushGoldenInferenceTransport {
    private final WebClient client;
    private final String provider;

    @Autowired
    public HttpPushGoldenInferenceTransport(WebClient.Builder builder,
            @Value("${app.pushquality.golden-inference.base-url:${spring.ai.ollama.base-url}}") String baseUrl,
            @Value("${app.pushquality.golden-inference.provider:LOCAL_AI}") String provider) {
        this.provider = provider;
        URI endpoint = URI.create(baseUrl);
        if (!Set.of("http", "https").contains(endpoint.getScheme()) || endpoint.getHost() == null
                || endpoint.getUserInfo() != null || endpoint.getQuery() != null || endpoint.getFragment() != null
                || (endpoint.getPath() != null && !Set.of("", "/").contains(endpoint.getPath()))
                || !Set.of("LOCAL_AI", "OLLAMA").contains(provider)) {
            throw new IllegalArgumentException("Golden inference provider configuration is invalid");
        }
        // disableRetry is essential: a TCP reconnect must not replay a POST automatically.
        HttpClient http = HttpClient.create().followRedirect(false).disableRetry(true)
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 10_000);
        this.client = builder.clone().baseUrl(endpoint.toString())
            .clientConnector(new ReactorClientHttpConnector(http))
            .codecs(codecs -> codecs.defaultCodecs().maxInMemorySize(PushGoldenInferenceProtocol.MAX_BYTES)).build();
    }

    @Override
    public void requireSettings(PushGoldenInferencePort.Settings settings) {
        if (!provider.equals(settings.provider())) {
            throw new PushQualityFailure(CONFLICT, "GOLDEN_INFERENCE_PROVIDER_MISMATCH");
        }
    }

    @Override
    public Mono<Exchange> exchange(PushGoldenInferencePort.Request request) {
        return Mono.defer(() -> {
            requireSettings(request.settings());
            long started = System.nanoTime();
            return client.post().uri("/api/chat").contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON).bodyValue(request.body())
                .exchangeToMono(response -> {
                    if (response.headers().contentLength().orElse(0) > PushGoldenInferenceProtocol.MAX_BYTES) {
                        return response.releaseBody().then(Mono.error(new IllegalStateException("GOLDEN_INFERENCE_RESPONSE_TOO_LARGE")));
                    }
                    return response.bodyToMono(byte[].class).defaultIfEmpty(new byte[0])
                        .map(bytes -> new Exchange(response.statusCode().value(), bytes,
                            Math.max(0, (System.nanoTime() - started) / 1_000_000)));
                }).timeout(Duration.ofSeconds(request.settings().timeoutSeconds()));
        });
    }
}
