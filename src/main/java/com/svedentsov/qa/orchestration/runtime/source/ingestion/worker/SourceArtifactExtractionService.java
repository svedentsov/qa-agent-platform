package com.svedentsov.qa.orchestration.runtime.source.ingestion.worker;

import com.svedentsov.qa.ingestion.ContentExtractionService;
import com.svedentsov.qa.web.application.storage.ArtifactStorage;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

@Service
@RequiredArgsConstructor
public class SourceArtifactExtractionService {

    static final String PARSER_ID = "content-extraction-service:v1";

    private final ArtifactStorage artifactStorage;
    private final ContentExtractionService contentExtractionService;

    public Mono<SourceExtractionDraft> extract(SourceIngestionWorkItem item) {
        return Mono.defer(() -> artifactStorage.readUri(item.storageUri(), path -> {
                    verifyRawArtifact(path, item);
                    String content = contentExtractionService.extractContent(path, item.mimeType());
                    verifyRawArtifact(path, item);
                    if (content == null || content.isBlank()) {
                        throw new SourceIngestionPermanentException(
                                "The immutable source artifact produced no extractable content"
                        );
                    }
                    byte[] utf8 = content.getBytes(StandardCharsets.UTF_8);
                    return new SourceExtractionDraft(
                            content,
                            sha256(utf8),
                            content.codePointCount(0, content.length()),
                            utf8.length,
                            PARSER_ID
                    );
                }))
                .onErrorMap(
                        IllegalArgumentException.class,
                        error -> new SourceIngestionPermanentException(
                                "The source storage URI violates the ArtifactStorage boundary",
                                error
                        )
                );
    }

    private void verifyRawArtifact(Path path, SourceIngestionWorkItem item) throws Exception {
        long byteSize = Files.size(path);
        if (byteSize != item.contentSizeBytes()) {
            throw new SourceIngestionPermanentException(
                    "The immutable source artifact size no longer matches its registered version"
            );
        }
        String actualHash;
        try (InputStream stream = Files.newInputStream(path)) {
            MessageDigest digest = sha256Digest();
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = stream.read(buffer)) >= 0) {
                if (read > 0) {
                    digest.update(buffer, 0, read);
                }
            }
            actualHash = HexFormat.of().formatHex(digest.digest());
        }
        if (!actualHash.equals(item.contentHash())) {
            throw new SourceIngestionPermanentException(
                    "The immutable source artifact hash no longer matches its registered version"
            );
        }
    }

    private static String sha256(byte[] bytes) {
        return HexFormat.of().formatHex(sha256Digest().digest(bytes));
    }

    private static MessageDigest sha256Digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }
}
