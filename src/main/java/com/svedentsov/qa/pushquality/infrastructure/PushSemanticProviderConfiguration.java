package com.svedentsov.qa.pushquality.infrastructure;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.codec.ClientCodecConfigurer;
import org.springframework.web.reactive.function.client.WebClient;

import java.net.URI;
import java.time.Duration;
import java.util.Locale;
import java.util.Set;

/**
 * Isolated WebClient and hard limits for the private semantic provider path.
 */
@Configuration(proxyBeanMethods = false)
public class PushSemanticProviderConfiguration {

    public static final int ABSOLUTE_MAX_RESPONSE_BYTES = 262_144;
    private static final Set<String> ALLOWED_SCHEMES =
            Set.of("http", "https");

    @Bean
    PushSemanticProviderSettings pushSemanticProviderSettings(
            @Value("${app.pushquality.semantic-provider.response-timeout:"
                    + "PT5M}") Duration responseTimeout,
            @Value("${app.pushquality.semantic-provider.max-response-bytes:"
                    + "262144}") int maxResponseBytes
    ) {
        return new PushSemanticProviderSettings(
                responseTimeout,
                maxResponseBytes
        );
    }

    @Bean
    @Qualifier("pushSemanticProviderWebClient")
    WebClient pushSemanticProviderWebClient(
            WebClient.Builder builder,
            @Value("${spring.ai.ollama.base-url}") String baseUrl,
            PushSemanticProviderSettings settings
    ) {
        URI endpoint = trustedEndpoint(baseUrl);
        return builder.clone()
                .baseUrl(endpoint.toString())
                .codecs(configurer -> configureCodecs(
                        configurer,
                        settings.maxResponseBytes()
                ))
                .build();
    }

    private static void configureCodecs(
            ClientCodecConfigurer configurer,
            int maximumBytes
    ) {
        configurer.defaultCodecs().maxInMemorySize(maximumBytes);
    }

    private static URI trustedEndpoint(String value) {
        try {
            URI endpoint = URI.create(value);
            String scheme = endpoint.getScheme() == null
                    ? ""
                    : endpoint.getScheme().toLowerCase(Locale.ROOT);
            if (!ALLOWED_SCHEMES.contains(scheme)
                    || endpoint.getHost() == null
                    || endpoint.getHost().isBlank()
                    || endpoint.getUserInfo() != null
                    || endpoint.getQuery() != null
                    || endpoint.getFragment() != null
                    || endpoint.getPath() != null
                    && !endpoint.getPath().isBlank()
                    && !"/".equals(endpoint.getPath())) {
                throw new IllegalArgumentException(
                        "semantic provider endpoint is invalid"
                );
            }
            return endpoint;
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(
                    "semantic provider endpoint is invalid"
            );
        }
    }

    record PushSemanticProviderSettings(
            Duration responseTimeout,
            int maxResponseBytes
    ) {

        PushSemanticProviderSettings {
            if (responseTimeout == null
                    || responseTimeout.isNegative()
                    || responseTimeout.isZero()
                    || responseTimeout.compareTo(
                    Duration.ofMinutes(30)
            ) > 0) {
                throw new IllegalArgumentException(
                        "semantic provider timeout is invalid"
                );
            }
            if (maxResponseBytes < 1024
                    || maxResponseBytes
                    > ABSOLUTE_MAX_RESPONSE_BYTES) {
                throw new IllegalArgumentException(
                        "semantic provider response limit is invalid"
                );
            }
        }
    }
}
