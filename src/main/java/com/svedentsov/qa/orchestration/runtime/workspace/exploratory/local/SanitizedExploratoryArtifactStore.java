package com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserArtifactClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.EvidenceKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.SanitizationStatus;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Хранит только уже очищенные материалы под непрозрачными ссылками. */
public final class SanitizedExploratoryArtifactStore {

    private static final String REF_PREFIX = "artifact://sanitized/";
    private static final byte[] PNG_SIGNATURE = new byte[] {
            (byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a
    };

    private final Path root;
    private final Path sanitizedRoot;
    private final long maximumBytes;
    private final ObjectMapper mapper;

    public SanitizedExploratoryArtifactStore(
            LocalExploratoryBrowserProperties properties,
            ObjectMapper mapper
    ) {
        LocalExploratoryBrowserProperties value = Objects.requireNonNull(properties, "properties");
        this.root = value.storageRoot().toAbsolutePath().normalize();
        this.sanitizedRoot = root.resolve("sanitized").normalize();
        this.maximumBytes = value.maximumArtifactBytes();
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        if (root.getParent() == null) {
            throw new SecurityException("J4_LOCAL_STORAGE_FILESYSTEM_ROOT_REJECTED");
        }
        requireInside(root, sanitizedRoot);
        initialize();
    }

    public BrowserArtifactClaim persist(
            UUID artifactId,
            EvidenceKind kind,
            byte[] safeContent,
            Instant capturedAt
    ) {
        UUID id = Objects.requireNonNull(artifactId, "artifactId");
        EvidenceKind evidenceKind = Objects.requireNonNull(kind, "kind");
        byte[] bytes = Objects.requireNonNull(safeContent, "safeContent").clone();
        if (bytes.length == 0 || bytes.length > maximumBytes) {
            throw rejected("J4_SANITIZED_ARTIFACT_SIZE_INVALID");
        }
        validateFormat(evidenceKind, bytes);
        String contentHash = LocalBrowserReceiptCodec.sha256(bytes);
        String scannerHash = scannerHash(evidenceKind, contentHash, bytes.length);
        String ref = REF_PREFIX + id;
        requireSafeSanitizedRoot();
        Path target = pathFor(id);
        writeExactly(target, bytes, contentHash);
        return new BrowserArtifactClaim(id, evidenceKind, ref, contentHash, contentHash,
                bytes.length, SanitizationStatus.CLEAN, scannerHash,
                Objects.requireNonNull(capturedAt, "capturedAt"));
    }

    public byte[] readVerified(BrowserArtifactClaim claim) {
        BrowserArtifactClaim value = Objects.requireNonNull(claim, "claim");
        if (!value.sanitizationStatus().safeToPersist()
                || !value.safeStorageRef().equals(REF_PREFIX + value.artifactId())) {
            throw rejected("J4_SANITIZED_ARTIFACT_REFERENCE_INVALID");
        }
        requireSafeSanitizedRoot();
        Path path = pathFor(value.artifactId());
        try {
            if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(path)) {
                throw rejected("J4_SANITIZED_ARTIFACT_SOURCE_MISSING");
            }
            long actualSize = Files.size(path);
            if (actualSize < 1 || actualSize > maximumBytes || actualSize != value.byteSize()) {
                throw rejected("J4_SANITIZED_ARTIFACT_SOURCE_MISMATCH");
            }
            byte[] bytes = Files.readAllBytes(path);
            String hash = LocalBrowserReceiptCodec.sha256(bytes);
            if (bytes.length != actualSize
                    || !hash.equals(value.safeContentHash())
                    || !hash.equals(value.sourceHash())
                    || !scannerHash(value.kind(), hash, bytes.length).equals(value.scannerReceiptHash())) {
                throw rejected("J4_SANITIZED_ARTIFACT_SOURCE_MISMATCH");
            }
            validateFormat(value.kind(), bytes);
            return bytes;
        } catch (RuntimeException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException("J4_SANITIZED_ARTIFACT_READ_FAILED", error);
        }
    }

    public Path storageRoot() {
        return root;
    }

    private void initialize() {
        try {
            LocalExploratoryRunStorage.requireNoReparseInExistingChain(root);
            Files.createDirectories(root);
            LocalExploratoryRunStorage.requireNoReparseInExistingChain(root);
            Files.createDirectories(sanitizedRoot);
            Files.createDirectories(root.resolve("runs"));
            LocalExploratoryRunStorage.requireNoReparseInExistingChain(sanitizedRoot);
            LocalExploratoryRunStorage.requireNoReparseInExistingChain(root.resolve("runs"));
            if (Files.isSymbolicLink(sanitizedRoot) || Files.isSymbolicLink(root.resolve("runs"))) {
                throw rejected("J4_LOCAL_STORAGE_SYMLINK_REJECTED");
            }
        } catch (RuntimeException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException("J4_LOCAL_STORAGE_INIT_FAILED", error);
        }
    }

    private void requireSafeSanitizedRoot() {
        try {
            LocalExploratoryRunStorage.requireNoReparseInExistingChain(root);
            LocalExploratoryRunStorage.requireNoReparseInExistingChain(sanitizedRoot);
            if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)
                    || !Files.isDirectory(sanitizedRoot, LinkOption.NOFOLLOW_LINKS)) {
                throw new SecurityException("J4_SANITIZED_STORAGE_ROOT_INVALID");
            }
            Path realRoot = root.toRealPath();
            Path realSanitized = sanitizedRoot.toRealPath();
            if (!realSanitized.startsWith(realRoot) || realSanitized.equals(realRoot)
                    || !realSanitized.getParent().equals(realRoot)) {
                throw new SecurityException("J4_SANITIZED_STORAGE_ROOT_ESCAPE");
            }
        } catch (RuntimeException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException("J4_SANITIZED_STORAGE_ROOT_VALIDATION_FAILED", error);
        }
    }

    private void writeExactly(Path target, byte[] bytes, String contentHash) {
        try {
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                if (Files.isSymbolicLink(target)
                        || !contentHash.equals(LocalBrowserReceiptCodec.sha256(Files.readAllBytes(target)))) {
                    throw rejected("J4_SANITIZED_ARTIFACT_ID_CONFLICT");
                }
                return;
            }
            Path temporary = sanitizedRoot.resolve(target.getFileName() + ".tmp-" + UUID.randomUUID())
                    .toAbsolutePath().normalize();
            requireInside(sanitizedRoot, temporary);
            try {
                Files.write(temporary, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                try (var channel = java.nio.channels.FileChannel.open(
                        temporary, StandardOpenOption.WRITE)) {
                    channel.force(true);
                }
                try {
                    Files.move(temporary, target);
                } catch (java.nio.file.FileAlreadyExistsException concurrentReplay) {
                    if (Files.isSymbolicLink(target)
                            || !contentHash.equals(LocalBrowserReceiptCodec.sha256(
                            Files.readAllBytes(target)))) {
                        throw rejected("J4_SANITIZED_ARTIFACT_ID_CONFLICT");
                    }
                }
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (RuntimeException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException("J4_SANITIZED_ARTIFACT_WRITE_FAILED", error);
        }
    }

    private Path pathFor(UUID id) {
        Path path = sanitizedRoot.resolve(id + ".artifact").toAbsolutePath().normalize();
        requireInside(sanitizedRoot, path);
        return path;
    }

    private String scannerHash(EvidenceKind kind, String contentHash, long size) {
        return LocalBrowserReceiptCodec.sha256(
                "j4-local-artifact-scanner-v1\n" + kind + "\n" + contentHash + "\n" + size);
    }

    private void validateFormat(EvidenceKind kind, byte[] bytes) {
        if (kind == EvidenceKind.SCREENSHOT) {
            validatePng(bytes);
            return;
        }
        JsonNode document;
        try {
            document = mapper.readTree(bytes);
        } catch (Exception error) {
            throw new IllegalArgumentException("J4_SANITIZED_JSON_INVALID", error);
        }
        if (document == null || !document.isObject()) throw rejected("J4_SANITIZED_JSON_INVALID");
        String expectedSchema = switch (kind) {
            case HAR -> "j4-sanitized-har-v1";
            case CONSOLE -> "j4-sanitized-console-v1";
            case ACCESSIBILITY -> "j4-sanitized-accessibility-v1";
            case SCREENSHOT -> throw new IllegalStateException("unreachable");
        };
        if (!fields(document).equals(Set.of("schemaVersion", "entries"))
                || !expectedSchema.equals(document.path("schemaVersion").asText())
                || !document.path("entries").isArray()
                || document.path("entries").size() > 10_000) {
            throw rejected("J4_SANITIZED_JSON_SCHEMA_INVALID");
        }
        rejectSensitiveFields(document);
        validateEntries(kind, document.path("entries"));
    }

    private void validateEntries(EvidenceKind kind, JsonNode entries) {
        switch (kind) {
            case HAR -> validateHarEntries(entries);
            case CONSOLE -> validateConsoleEntries(entries);
            case ACCESSIBILITY -> validateAccessibilityEntries(entries);
            case SCREENSHOT -> throw new IllegalStateException("unreachable");
        }
    }

    private void validateHarEntries(JsonNode entries) {
        Set<String> expected = Set.of("sequence", "method", "origin", "pathHash",
                "resourceType", "navigation", "blockedReason", "observedAt");
        for (int index = 0; index < entries.size(); index++) {
            JsonNode entry = entries.get(index);
            if (!entry.isObject() || !fields(entry).equals(expected)
                    || entry.path("sequence").asInt(-1) != index + 1
                    || !safeToken(entry.path("method"), 80)
                    || !safeOrigin(entry.path("origin"))
                    || !sha256(entry.path("pathHash"))
                    || !safeToken(entry.path("resourceType"), 80)
                    || !entry.path("navigation").isBoolean()
                    || !Set.of("NONE", "ORIGIN", "METHOD")
                    .contains(entry.path("blockedReason").asText())
                    || !instant(entry.path("observedAt"))) {
                throw rejected("J4_SANITIZED_HAR_ENTRY_INVALID");
            }
        }
    }

    private void validateConsoleEntries(JsonNode entries) {
        Set<String> expected = Set.of(
                "sequence", "level", "messageHash", "byteLength", "observedAt");
        for (int index = 0; index < entries.size(); index++) {
            JsonNode entry = entries.get(index);
            if (!entry.isObject() || !fields(entry).equals(expected)
                    || entry.path("sequence").asInt(-1) != index + 1
                    || !safeToken(entry.path("level"), 80)
                    || !sha256(entry.path("messageHash"))
                    || !boundedInteger(entry.path("byteLength"), 0, 16 * 1024 * 1024)
                    || !instant(entry.path("observedAt"))) {
                throw rejected("J4_SANITIZED_CONSOLE_ENTRY_INVALID");
            }
        }
    }

    private void validateAccessibilityEntries(JsonNode entries) {
        Set<String> counts = Set.of(
                "imagesWithoutAlt", "inputsWithoutLabel", "buttonsWithoutName", "headings", "landmarks");
        if (entries.size() != 1 || !entries.get(0).isObject()
                || !fields(entries.get(0)).equals(Set.of("counts"))
                || !entries.get(0).path("counts").isObject()
                || !fields(entries.get(0).path("counts")).equals(counts)) {
            throw rejected("J4_SANITIZED_ACCESSIBILITY_ENTRY_INVALID");
        }
        for (String field : counts) {
            if (!boundedInteger(entries.get(0).path("counts").path(field), 0, 1_000_000)) {
                throw rejected("J4_SANITIZED_ACCESSIBILITY_ENTRY_INVALID");
            }
        }
    }

    private boolean safeOrigin(JsonNode node) {
        if (!node.isTextual() || node.textValue().length() > 512) return false;
        String value = node.textValue();
        if (Set.of("blocked-origin", "invalid-origin").contains(value)) return true;
        try {
            java.net.URI uri = java.net.URI.create(value);
            return uri.isAbsolute() && uri.getHost() != null && uri.getUserInfo() == null
                    && uri.getRawPath().isEmpty() && uri.getRawQuery() == null
                    && uri.getRawFragment() == null && uri.getPort() > 0
                    && Set.of("http", "https").contains(uri.getScheme().toLowerCase(Locale.ROOT));
        } catch (RuntimeException error) {
            return false;
        }
    }

    private boolean safeToken(JsonNode node, int maximum) {
        return node.isTextual() && !node.textValue().isBlank()
                && node.textValue().length() <= maximum
                && node.textValue().matches("[A-Za-z0-9._:-]+");
    }

    private boolean sha256(JsonNode node) {
        return node.isTextual() && node.textValue().matches("[0-9a-f]{64}");
    }

    private boolean boundedInteger(JsonNode node, int minimum, int maximum) {
        return node.isIntegralNumber() && node.canConvertToInt()
                && node.intValue() >= minimum && node.intValue() <= maximum;
    }

    private boolean instant(JsonNode node) {
        if (!node.isTextual()) return false;
        try {
            Instant.parse(node.textValue());
            return true;
        } catch (RuntimeException error) {
            return false;
        }
    }

    private Set<String> fields(JsonNode node) {
        Set<String> result = new LinkedHashSet<>();
        node.fieldNames().forEachRemaining(result::add);
        return result;
    }

    private void validatePng(byte[] bytes) {
        if (bytes.length < PNG_SIGNATURE.length + 12) throw rejected("J4_SCREENSHOT_NOT_PNG");
        for (int index = 0; index < PNG_SIGNATURE.length; index++) {
            if (bytes[index] != PNG_SIGNATURE[index]) throw rejected("J4_SCREENSHOT_NOT_PNG");
        }
        int offset = PNG_SIGNATURE.length;
        boolean header = false;
        boolean imageData = false;
        boolean end = false;
        while (offset <= bytes.length - 12) {
            long length = Integer.toUnsignedLong(java.nio.ByteBuffer.wrap(bytes, offset, 4).getInt());
            if (length > Integer.MAX_VALUE || offset + 12L + length > bytes.length) {
                throw rejected("J4_SCREENSHOT_PNG_STRUCTURE_INVALID");
            }
            String type = new String(bytes, offset + 4, 4, java.nio.charset.StandardCharsets.US_ASCII);
            if (!Set.of("IHDR", "PLTE", "IDAT", "IEND").contains(type)) {
                throw rejected("J4_SCREENSHOT_PNG_METADATA_REJECTED");
            }
            if (!header && !("IHDR".equals(type) && length == 13)) {
                throw rejected("J4_SCREENSHOT_PNG_STRUCTURE_INVALID");
            }
            header = true;
            imageData |= "IDAT".equals(type);
            offset += Math.toIntExact(12L + length);
            if ("IEND".equals(type)) {
                if (length != 0 || offset != bytes.length) {
                    throw rejected("J4_SCREENSHOT_PNG_STRUCTURE_INVALID");
                }
                end = true;
                break;
            }
        }
        if (!header || !imageData || !end) throw rejected("J4_SCREENSHOT_PNG_STRUCTURE_INVALID");
        try {
            var image = ImageIO.read(new ByteArrayInputStream(bytes));
            if (image == null || image.getWidth() < 1 || image.getHeight() < 1
                    || (long) image.getWidth() * image.getHeight() > 20_000_000L) {
                throw rejected("J4_SCREENSHOT_PNG_DECODE_INVALID");
            }
        } catch (RuntimeException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalArgumentException("J4_SCREENSHOT_PNG_DECODE_INVALID", error);
        }
    }

    private void rejectSensitiveFields(JsonNode node) {
        Set<String> prohibited = Set.of("cookie", "cookies", "authorization", "headers",
                "query", "querystring", "postdata", "requestbody", "responsebody",
                "message", "text", "value", "html", "dom");
        if (node.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                if (prohibited.contains(field.getKey().toLowerCase(Locale.ROOT))) {
                    throw rejected("J4_SANITIZED_JSON_SENSITIVE_FIELD");
                }
                rejectSensitiveFields(field.getValue());
            }
        } else if (node.isArray()) {
            node.forEach(this::rejectSensitiveFields);
        }
    }

    private static void requireInside(Path parent, Path child) {
        if (!child.startsWith(parent)) throw new SecurityException("J4_LOCAL_STORAGE_ESCAPE_REJECTED");
    }

    private IllegalArgumentException rejected(String code) {
        return new IllegalArgumentException(code);
    }
}
