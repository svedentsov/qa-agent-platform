package com.svedentsov.qa.ingestion;

import com.svedentsov.qa.shared.exception.ProcessingException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClient;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import java.util.Set;

@Service
public class TikaServerDocumentParserClient implements DocumentParserClient {

    private static final Set<String> LOOPBACK_HOSTS = Set.of("localhost", "127.0.0.1", "::1");

    private final WebClient webClient;
    private final Duration timeout;
    private final long maxInputBytes;

    public TikaServerDocumentParserClient(
            WebClient.Builder webClientBuilder,
            @Value("${app.security.document-parser.base-url:http://document-parser:9998}") String baseUrl,
            @Value("${app.security.document-parser.timeout:PT30S}") Duration timeout,
            @Value("${app.security.document-parser.max-response-bytes:10485760}") int maxResponseBytes,
            @Value("${app.file-storage.max-file-size-mb:25}") long maxFileSizeMb
    ) {
        URI endpoint = requireTrustedEndpoint(baseUrl);
        if (timeout == null || timeout.isZero() || timeout.isNegative() || timeout.compareTo(Duration.ofMinutes(2)) > 0) {
            throw new IllegalArgumentException("Document parser timeout must be between 1 ms and 2 minutes");
        }
        if (maxResponseBytes < 1 || maxResponseBytes > 16 * 1024 * 1024) {
            throw new IllegalArgumentException("Document parser response limit must be between 1 byte and 16 MiB");
        }
        if (maxFileSizeMb < 1 || maxFileSizeMb > 128) {
            throw new IllegalArgumentException("Document parser input limit must be between 1 MiB and 128 MiB");
        }

        this.webClient = webClientBuilder.clone()
                .baseUrl(endpoint.toString())
                .codecs(configurer -> configurer.defaultCodecs().maxInMemorySize(maxResponseBytes))
                .build();
        this.timeout = timeout;
        this.maxInputBytes = Math.multiplyExact(maxFileSizeMb, 1024L * 1024L);
    }

    @Override
    public String parse(Path path, String mimeType) {
        Path input = requireSafeInput(path);
        MediaType contentType = safeMediaType(mimeType);
        String filename = input.getFileName() == null ? "document" : input.getFileName().toString();

        try {
            String extracted = webClient.put()
                    .uri("/tika")
                    .contentType(contentType)
                    .accept(MediaType.TEXT_HTML)
                    .header(
                            "Content-Disposition",
                            ContentDisposition.attachment()
                                    .filename(filename, StandardCharsets.UTF_8)
                                    .build()
                                    .toString()
                    )
                    .body(BodyInserters.fromResource(new FileSystemResource(input)))
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, response -> response.createException())
                    .bodyToMono(String.class)
                    .timeout(timeout)
                    .block();
            if (extracted == null) {
                throw new ProcessingException("Document parser returned an empty response");
            }
            return extracted;
        } catch (ProcessingException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new ProcessingException("Document parsing failed", exception);
        }
    }

    private Path requireSafeInput(Path path) {
        if (path == null) {
            throw new ProcessingException("Document path is required");
        }
        try {
            Path normalized = path.toAbsolutePath().normalize();
            if (!Files.isRegularFile(normalized) || Files.isSymbolicLink(normalized)) {
                throw new ProcessingException("Document is not a regular file");
            }
            if (Files.size(normalized) > maxInputBytes) {
                throw new ProcessingException("Document exceeds the configured parsing limit");
            }
            return normalized;
        } catch (ProcessingException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new ProcessingException("Document cannot be read", exception);
        }
    }

    private MediaType safeMediaType(String value) {
        if (value == null || value.isBlank()) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
        try {
            return MediaType.parseMediaType(value);
        } catch (IllegalArgumentException ignored) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
    }

    private URI requireTrustedEndpoint(String value) {
        try {
            URI uri = URI.create(value == null ? "" : value.strip());
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            boolean trustedHost = "document-parser".equals(host) || LOOPBACK_HOSTS.contains(host);
            int port = uri.getPort() == -1 ? 80 : uri.getPort();
            if (!"http".equalsIgnoreCase(uri.getScheme())
                    || !trustedHost
                    || port != 9998
                    || uri.getUserInfo() != null
                    || uri.getQuery() != null
                    || uri.getFragment() != null
                    || (uri.getPath() != null && !uri.getPath().isBlank() && !"/".equals(uri.getPath()))) {
                throw new IllegalArgumentException("Document parser endpoint must be http://document-parser:9998");
            }
            return URI.create("http://" + (host.contains(":") ? "[" + host + "]" : host) + ":9998");
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Invalid trusted document parser endpoint", exception);
        }
    }
}
