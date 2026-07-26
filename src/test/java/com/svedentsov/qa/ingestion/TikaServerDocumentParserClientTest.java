package com.svedentsov.qa.ingestion;

import com.svedentsov.qa.shared.exception.ProcessingException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;

import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TikaServerDocumentParserClientTest {

    @TempDir
    Path tempDir;

    @Test
    void rejectsEndpointOutsideDedicatedSidecarOrLoopback() {
        assertThatThrownBy(() -> client("https://attacker.example.test", 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid trusted document parser endpoint");
    }

    @Test
    void rejectsOversizedInputBeforeOpeningNetworkConnection() throws Exception {
        Path input = tempDir.resolve("oversized.pdf");
        try (SeekableByteChannel channel = Files.newByteChannel(
                input,
                StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE
        )) {
            channel.position(1024L * 1024L);
            channel.write(ByteBuffer.wrap(new byte[]{1}));
        }

        assertThatThrownBy(() -> client("http://document-parser:9998", 1)
                .parse(input, "application/pdf"))
                .isInstanceOf(ProcessingException.class)
                .hasMessageContaining("configured parsing limit");
    }

    @Test
    void rejectsSymbolicLinkBeforeOpeningNetworkConnection() throws Exception {
        Path target = tempDir.resolve("target.pdf");
        Files.writeString(target, "document");
        Path link = tempDir.resolve("link.pdf");
        try {
            Files.createSymbolicLink(link, target);
        } catch (UnsupportedOperationException | SecurityException | java.io.IOException exception) {
            return;
        }

        assertThatThrownBy(() -> client("http://document-parser:9998", 1)
                .parse(link, "application/pdf"))
                .isInstanceOf(ProcessingException.class)
                .hasMessageContaining("regular file");
    }

    @Test
    void failsClosedWhenParserResponseExceedsConfiguredLimit() throws Exception {
        Path input = tempDir.resolve("document.pdf");
        Files.writeString(input, "small input");
        DisposableServer server = HttpServer.create()
                .host("127.0.0.1")
                .port(9998)
                .handle((request, response) -> response.sendString(Mono.just("x".repeat(2048))))
                .bindNow();
        try {
            assertThatThrownBy(() -> client(
                    "http://127.0.0.1:9998", Duration.ofSeconds(2), 1024, 1
            ).parse(input, "application/pdf"))
                    .isInstanceOf(ProcessingException.class)
                    .hasMessage("Document parsing failed");
        } finally {
            server.disposeNow();
        }
    }

    @Test
    void failsClosedWhenParserDoesNotRespondBeforeDeadline() throws Exception {
        Path input = tempDir.resolve("document.pdf");
        Files.writeString(input, "small input");
        DisposableServer server = HttpServer.create()
                .host("127.0.0.1")
                .port(9998)
                .handle((request, response) -> response.sendString(
                        Mono.just("<html>late</html>").delayElement(Duration.ofSeconds(2))))
                .bindNow();
        try {
            assertThatThrownBy(() -> client(
                    "http://127.0.0.1:9998", Duration.ofMillis(100), 1024, 1
            ).parse(input, "application/pdf"))
                    .isInstanceOf(ProcessingException.class)
                    .hasMessage("Document parsing failed");
        } finally {
            server.disposeNow();
        }
    }

    private TikaServerDocumentParserClient client(String baseUrl, long maxFileSizeMb) {
        return client(baseUrl, Duration.ofSeconds(1), 1024, maxFileSizeMb);
    }

    private TikaServerDocumentParserClient client(
            String baseUrl,
            Duration timeout,
            int maxResponseBytes,
            long maxFileSizeMb
    ) {
        return new TikaServerDocumentParserClient(
                WebClient.builder(),
                baseUrl,
                timeout,
                maxResponseBytes,
                maxFileSizeMb
        );
    }
}
