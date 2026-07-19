package com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.BrowserArtifactClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.EvidenceKind;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.SanitizationStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SanitizedExploratoryArtifactStoreTest {

    @TempDir Path temporary;

    @Test
    void persistsAndRereadsOnlyOpaqueHashBoundSanitizedArtifact() {
        SanitizedExploratoryArtifactStore store = store();
        byte[] safeConsole = """
                {"schemaVersion":"j4-sanitized-console-v1","entries":[
                  {"sequence":1,"level":"error","messageHash":"%s","byteLength":12,
                   "observedAt":"2026-07-13T10:00:00Z"}
                ]}
                """.formatted("a".repeat(64)).getBytes(StandardCharsets.UTF_8);

        BrowserArtifactClaim claim = store.persist(
                UUID.randomUUID(), EvidenceKind.CONSOLE, safeConsole, Instant.parse("2026-07-13T10:00:00Z"));

        assertTrue(claim.safeStorageRef().startsWith("artifact://sanitized/"));
        assertArrayEquals(safeConsole, store.readVerified(claim));
    }

    @Test
    void rejectsRawConsoleFieldBeforeWriting() {
        SanitizedExploratoryArtifactStore store = store();
        byte[] raw = """
                {"schemaVersion":"j4-sanitized-console-v1","entries":[{"message":"secret"}]}
                """.getBytes(StandardCharsets.UTF_8);

        assertThrows(IllegalArgumentException.class, () -> store.persist(
                UUID.randomUUID(), EvidenceKind.CONSOLE, raw, Instant.now()));
    }

    @Test
    void detectsDurableFileTamperingOnReread() throws Exception {
        SanitizedExploratoryArtifactStore store = store();
        UUID id = UUID.randomUUID();
        byte[] safeHar = """
                {"schemaVersion":"j4-sanitized-har-v1","entries":[]}
                """.getBytes(StandardCharsets.UTF_8);
        BrowserArtifactClaim claim = store.persist(id, EvidenceKind.HAR, safeHar, Instant.now());
        Files.write(temporary.resolve("sanitized").resolve(id + ".artifact"),
                "tampered".getBytes(StandardCharsets.UTF_8));

        assertThrows(IllegalArgumentException.class, () -> store.readVerified(claim));
    }

    @Test
    void acceptsDecodedMetadataFreePngAndRejectsSignatureOnlyBytes() throws Exception {
        SanitizedExploratoryArtifactStore store = store();
        BufferedImage image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, "png", output));

        BrowserArtifactClaim claim = store.persist(
                UUID.randomUUID(), EvidenceKind.SCREENSHOT, output.toByteArray(), Instant.now());
        assertArrayEquals(output.toByteArray(), store.readVerified(claim));
        assertThrows(IllegalArgumentException.class, () -> store.persist(
                UUID.randomUUID(), EvidenceKind.SCREENSHOT,
                new byte[] {(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a},
                Instant.now()));
    }

    @Test
    void acceptsAllThreeSanitizedJsonContracts() {
        SanitizedExploratoryArtifactStore store = store();
        byte[] har = json(Map.of(
                "schemaVersion", "j4-sanitized-har-v1",
                "entries", List.of(Map.of(
                        "sequence", 1,
                        "method", "GET",
                        "origin", "https://example.test:443",
                        "pathHash", "a".repeat(64),
                        "resourceType", "document",
                        "navigation", true,
                        "blockedReason", "NONE",
                        "observedAt", "2026-07-13T10:00:00Z"
                ))
        ));
        byte[] console = json(Map.of(
                "schemaVersion", "j4-sanitized-console-v1",
                "entries", List.of(Map.of(
                        "sequence", 1,
                        "level", "error",
                        "messageHash", "b".repeat(64),
                        "byteLength", 10,
                        "observedAt", "2026-07-13T10:00:00Z"
                ))
        ));
        byte[] accessibility = json(Map.of(
                "schemaVersion", "j4-sanitized-accessibility-v1",
                "entries", List.of(Map.of("counts", Map.of(
                        "imagesWithoutAlt", 0,
                        "inputsWithoutLabel", 1,
                        "buttonsWithoutName", 2,
                        "headings", 3,
                        "landmarks", 4
                )))
        ));

        assertArrayEquals(har, store.readVerified(store.persist(
                UUID.randomUUID(), EvidenceKind.HAR, har, Instant.now())));
        assertArrayEquals(console, store.readVerified(store.persist(
                UUID.randomUUID(), EvidenceKind.CONSOLE, console, Instant.now())));
        assertArrayEquals(accessibility, store.readVerified(store.persist(
                UUID.randomUUID(), EvidenceKind.ACCESSIBILITY, accessibility, Instant.now())));
    }

    @Test
    void schemaAndEntryValidatorsRejectMalformedValuesAtEveryBoundary() {
        SanitizedExploratoryArtifactStore store = store();
        for (byte[] invalid : List.of(
                "not-json".getBytes(StandardCharsets.UTF_8),
                "null".getBytes(StandardCharsets.UTF_8),
                "[]".getBytes(StandardCharsets.UTF_8),
                json(Map.of("schemaVersion", "j4-sanitized-console-v1")),
                json(Map.of("schemaVersion", "wrong", "entries", List.of())),
                json(Map.of("schemaVersion", "j4-sanitized-console-v1", "entries", Map.of()))
        )) {
            assertThrows(IllegalArgumentException.class, () -> store.persist(
                    UUID.randomUUID(), EvidenceKind.CONSOLE, invalid, Instant.now()));
        }

        assertInvalidEntry(store, EvidenceKind.HAR, "j4-sanitized-har-v1", "text");
        assertInvalidEntry(store, EvidenceKind.HAR, "j4-sanitized-har-v1", Map.of());
        assertInvalidEntry(store, EvidenceKind.CONSOLE, "j4-sanitized-console-v1", Map.of(
                "sequence", 2,
                "level", "error",
                "messageHash", "a".repeat(64),
                "byteLength", 1,
                "observedAt", "2026-07-13T10:00:00Z"
        ));
        assertInvalidEntry(store, EvidenceKind.ACCESSIBILITY, "j4-sanitized-accessibility-v1", Map.of());
        assertInvalidEntry(store, EvidenceKind.ACCESSIBILITY, "j4-sanitized-accessibility-v1", Map.of(
                "counts", Map.of(
                        "imagesWithoutAlt", -1,
                        "inputsWithoutLabel", 0,
                        "buttonsWithoutName", 0,
                        "headings", 0,
                        "landmarks", 0
                )
        ));

        JsonNode oversized = new ObjectMapper().valueToTree(java.util.Collections.nCopies(10_001, Map.of()));
        byte[] oversizedDocument = json(Map.of(
                "schemaVersion", "j4-sanitized-console-v1",
                "entries", oversized
        ));
        assertThrows(IllegalArgumentException.class, () -> store.persist(
                UUID.randomUUID(), EvidenceKind.CONSOLE, oversizedDocument, Instant.now()));
    }

    @Test
    void scalarSanitizersCoverUriTokenHashIntegerAndInstantBoundaries() {
        SanitizedExploratoryArtifactStore store = store();
        assertFalse(bool(store, "safeOrigin", number(1)));
        assertFalse(bool(store, "safeOrigin", text("x".repeat(513))));
        assertTrue(bool(store, "safeOrigin", text("blocked-origin")));
        assertTrue(bool(store, "safeOrigin", text("invalid-origin")));
        for (String unsafe : List.of(
                "relative", "http://user@example.test:80", "http://example.test:80/path",
                "http://example.test:80?query", "http://example.test:80#fragment",
                "http://example.test", "ftp://example.test:21", "http://["
        )) {
            assertFalse(bool(store, "safeOrigin", text(unsafe)), unsafe);
        }
        assertTrue(bool(store, "safeOrigin", text("http://example.test:80")));
        assertTrue(bool(store, "safeOrigin", text("HTTPS://example.test:443")));

        assertFalse(bool(store, "safeToken", number(1), 5));
        assertFalse(bool(store, "safeToken", text(" "), 5));
        assertFalse(bool(store, "safeToken", text("abcdef"), 5));
        assertFalse(bool(store, "safeToken", text("a/b"), 5));
        assertTrue(bool(store, "safeToken", text("a-b"), 5));
        assertFalse(bool(store, "sha256", number(1)));
        assertFalse(bool(store, "sha256", text("A".repeat(64))));
        assertTrue(bool(store, "sha256", text("a".repeat(64))));
        assertFalse(bool(store, "boundedInteger", text("1"), 0, 2));
        assertFalse(bool(store, "boundedInteger",
                JsonNodeFactory.instance.numberNode(new java.math.BigInteger("9".repeat(40))), 0, 2));
        assertFalse(bool(store, "boundedInteger", number(-1), 0, 2));
        assertFalse(bool(store, "boundedInteger", number(3), 0, 2));
        assertTrue(bool(store, "boundedInteger", number(2), 0, 2));
        assertFalse(bool(store, "instant", number(1)));
        assertFalse(bool(store, "instant", text("bad")));
        assertTrue(bool(store, "instant", text("2026-07-13T10:00:00Z")));
    }

    @Test
    void recursiveSensitiveFieldScanRejectsObjectsAndArraysButAllowsOpaqueValues() {
        SanitizedExploratoryArtifactStore store = store();
        invoke(store, "rejectSensitiveFields", new Class<?>[]{JsonNode.class},
                new ObjectMapper().valueToTree(Map.of("safe", List.of(Map.of("hash", "a".repeat(64))))));
        assertThrows(IllegalArgumentException.class, () -> invoke(
                store,
                "rejectSensitiveFields",
                new Class<?>[]{JsonNode.class},
                new ObjectMapper().valueToTree(Map.of("safe", List.of(Map.of("Authorization", "secret"))))
        ));
    }

    @Test
    void persistenceReplayAndClaimVerificationRejectConflictsMissingSourcesAndRebinding() throws Exception {
        SanitizedExploratoryArtifactStore store = store();
        UUID id = UUID.randomUUID();
        byte[] content = """
                {"schemaVersion":"j4-sanitized-console-v1","entries":[]}
                """.getBytes(StandardCharsets.UTF_8);
        BrowserArtifactClaim claim = store.persist(id, EvidenceKind.CONSOLE, content, Instant.now());
        assertEquals(claim, store.persist(id, EvidenceKind.CONSOLE, content, claim.capturedAt()));
        assertThrows(IllegalArgumentException.class, () -> store.persist(
                id,
                EvidenceKind.CONSOLE,
                """
                        {"schemaVersion":"j4-sanitized-console-v1","entries":[
                        {"sequence":1,"level":"info","messageHash":"%s","byteLength":1,
                        "observedAt":"2026-07-13T10:00:00Z"}]}
                        """.formatted("a".repeat(64)).getBytes(StandardCharsets.UTF_8),
                Instant.now()));

        BrowserArtifactClaim blocked = new BrowserArtifactClaim(
                UUID.randomUUID(), EvidenceKind.CONSOLE, null, claim.sourceHash(), claim.safeContentHash(),
                claim.byteSize(), SanitizationStatus.BLOCKED, claim.scannerReceiptHash(), claim.capturedAt());
        assertThrows(IllegalArgumentException.class, () -> store.readVerified(blocked));
        BrowserArtifactClaim rebound = copy(claim, UUID.randomUUID(),
                "artifact://sanitized/" + UUID.randomUUID(), claim.byteSize(), claim.sourceHash(),
                claim.safeContentHash(), claim.scannerReceiptHash(), SanitizationStatus.CLEAN);
        assertThrows(IllegalArgumentException.class, () -> store.readVerified(rebound));
        BrowserArtifactClaim missing = copy(claim, UUID.randomUUID(),
                "artifact://sanitized/" + UUID.randomUUID(), claim.byteSize(), claim.sourceHash(),
                claim.safeContentHash(), claim.scannerReceiptHash(), SanitizationStatus.CLEAN);
        assertThrows(IllegalArgumentException.class, () -> store.readVerified(missing));

        BrowserArtifactClaim wrongSize = copy(claim, claim.artifactId(), claim.safeStorageRef(),
                claim.byteSize() + 1, claim.sourceHash(), claim.safeContentHash(),
                claim.scannerReceiptHash(), SanitizationStatus.CLEAN);
        assertThrows(IllegalArgumentException.class, () -> store.readVerified(wrongSize));
        BrowserArtifactClaim wrongScanner = copy(claim, claim.artifactId(), claim.safeStorageRef(),
                claim.byteSize(), claim.sourceHash(), claim.safeContentHash(),
                "b".repeat(64), SanitizationStatus.CLEAN);
        assertThrows(IllegalArgumentException.class, () -> store.readVerified(wrongScanner));
    }

    @Test
    void artifactSizeHashAndMissingFileChecksFailClosed() throws Exception {
        SanitizedExploratoryArtifactStore store = store();
        assertThrows(IllegalArgumentException.class, () -> store.persist(
                UUID.randomUUID(), EvidenceKind.CONSOLE, new byte[0], Instant.now()));
        assertThrows(IllegalArgumentException.class, () -> store.persist(
                UUID.randomUUID(), EvidenceKind.CONSOLE, new byte[16 * 1024 * 1024 + 1], Instant.now()));

        byte[] content = json(Map.of("schemaVersion", "j4-sanitized-console-v1", "entries", List.of()));
        BrowserArtifactClaim claim = store.persist(UUID.randomUUID(), EvidenceKind.CONSOLE, content, Instant.now());
        BrowserArtifactClaim safeHashMismatch = copy(
                claim, claim.artifactId(), claim.safeStorageRef(), claim.byteSize(),
                claim.sourceHash(), "b".repeat(64), claim.scannerReceiptHash(), SanitizationStatus.REDACTED);
        assertThrows(IllegalArgumentException.class, () -> store.readVerified(safeHashMismatch));
        BrowserArtifactClaim sourceHashMismatch = copy(
                claim, claim.artifactId(), claim.safeStorageRef(), claim.byteSize(),
                "b".repeat(64), claim.safeContentHash(), claim.scannerReceiptHash(), SanitizationStatus.REDACTED);
        assertThrows(IllegalArgumentException.class, () -> store.readVerified(sourceHashMismatch));

        UUID missingId = UUID.randomUUID();
        BrowserArtifactClaim missing = copy(
                claim, missingId, "artifact://sanitized/" + missingId, claim.byteSize(),
                claim.sourceHash(), claim.safeContentHash(), claim.scannerReceiptHash(), SanitizationStatus.CLEAN);
        assertThrows(IllegalArgumentException.class, () -> store.readVerified(missing));

        Files.write(temporary.resolve("sanitized").resolve(claim.artifactId() + ".artifact"), new byte[0]);
        assertThrows(IllegalArgumentException.class, () -> store.readVerified(claim));

        assertThrows(SecurityException.class, () -> invoke(
                store,
                "requireInside",
                new Class<?>[]{Path.class, Path.class},
                temporary.resolve("parent").toAbsolutePath(),
                temporary.resolve("outside").toAbsolutePath()
        ));
    }

    @Test
    void harConsoleAndAccessibilityEntriesRejectEachInvalidFieldIndependently() {
        SanitizedExploratoryArtifactStore store = store();
        Map<String, Object> har = new LinkedHashMap<>(Map.of(
                "sequence", 1,
                "method", "GET",
                "origin", "https://example.test:443",
                "pathHash", "a".repeat(64),
                "resourceType", "document",
                "navigation", true,
                "blockedReason", "NONE",
                "observedAt", "2026-07-13T10:00:00Z"
        ));
        for (Map.Entry<String, Object> mutation : Map.<String, Object>of(
                "sequence", 2,
                "method", "bad method",
                "origin", "relative",
                "pathHash", "bad",
                "resourceType", "bad type",
                "navigation", "true",
                "blockedReason", "UNKNOWN",
                "observedAt", "bad"
        ).entrySet()) {
            Map<String, Object> invalid = new LinkedHashMap<>(har);
            invalid.put(mutation.getKey(), mutation.getValue());
            assertInvalidEntry(store, EvidenceKind.HAR, "j4-sanitized-har-v1", invalid);
        }

        Map<String, Object> console = new LinkedHashMap<>(Map.of(
                "sequence", 1,
                "level", "error",
                "messageHash", "a".repeat(64),
                "byteLength", 1,
                "observedAt", "2026-07-13T10:00:00Z"
        ));
        for (Map.Entry<String, Object> mutation : Map.<String, Object>of(
                "level", "bad level",
                "messageHash", "bad",
                "byteLength", -1,
                "observedAt", "bad"
        ).entrySet()) {
            Map<String, Object> invalid = new LinkedHashMap<>(console);
            invalid.put(mutation.getKey(), mutation.getValue());
            assertInvalidEntry(store, EvidenceKind.CONSOLE, "j4-sanitized-console-v1", invalid);
        }

        assertThrows(IllegalArgumentException.class, () -> invoke(
                store,
                "validateAccessibilityEntries",
                new Class<?>[]{JsonNode.class},
                new ObjectMapper().valueToTree(List.of())
        ));
        assertThrows(IllegalArgumentException.class, () -> invoke(
                store,
                "validateAccessibilityEntries",
                new Class<?>[]{JsonNode.class},
                new ObjectMapper().valueToTree(List.of("text"))
        ));
        assertThrows(IllegalArgumentException.class, () -> invoke(
                store,
                "validateAccessibilityEntries",
                new Class<?>[]{JsonNode.class},
                new ObjectMapper().valueToTree(List.of(Map.of("wrong", Map.of())))
        ));
        assertThrows(IllegalArgumentException.class, () -> invoke(
                store,
                "validateAccessibilityEntries",
                new Class<?>[]{JsonNode.class},
                new ObjectMapper().valueToTree(List.of(Map.of("counts", "wrong")))
        ));
        assertThrows(IllegalArgumentException.class, () -> invoke(
                store,
                "validateAccessibilityEntries",
                new Class<?>[]{JsonNode.class},
                new ObjectMapper().valueToTree(List.of(Map.of("counts", Map.of("headings", 1))))
        ));
        assertThrows(IllegalStateException.class, () -> invoke(
                store,
                "validateEntries",
                new Class<?>[]{EvidenceKind.class, JsonNode.class},
                EvidenceKind.SCREENSHOT,
                new ObjectMapper().createArrayNode()
        ));
    }

    @Test
    void pngStructureValidationRejectsSignatureLengthChunkOrderMetadataAndMissingData() throws Exception {
        SanitizedExploratoryArtifactStore store = store();
        byte[] valid = png();

        byte[] badSignature = valid.clone();
        badSignature[0] = 0;
        assertPngRejected(store, badSignature);

        byte[] hugeLength = valid.clone();
        java.util.Arrays.fill(hugeLength, 8, 12, (byte) 0xff);
        assertPngRejected(store, hugeLength);

        byte[] metadata = valid.clone();
        System.arraycopy("tEXt".getBytes(StandardCharsets.US_ASCII), 0, metadata, 12, 4);
        assertPngRejected(store, metadata);

        byte[] wrongFirstChunk = valid.clone();
        System.arraycopy("IDAT".getBytes(StandardCharsets.US_ASCII), 0, wrongFirstChunk, 12, 4);
        assertPngRejected(store, wrongFirstChunk);

        int idat = asciiIndex(valid, "IDAT");
        byte[] withoutImageData = valid.clone();
        System.arraycopy("PLTE".getBytes(StandardCharsets.US_ASCII), 0, withoutImageData, idat, 4);
        assertPngRejected(store, withoutImageData);

        int iend = asciiIndex(valid, "IEND");
        byte[] withoutEnd = java.util.Arrays.copyOf(valid, iend - 4);
        assertPngRejected(store, withoutEnd);

        byte[] trailing = java.util.Arrays.copyOf(valid, valid.length + 1);
        assertPngRejected(store, trailing);

        byte[] nonZeroEnd = java.util.Arrays.copyOf(valid, valid.length + 1);
        nonZeroEnd[iend - 1] = 1;
        assertPngRejected(store, nonZeroEnd);

        assertPngRejected(store, structurallyValidButUndecodablePng());
    }

    private SanitizedExploratoryArtifactStore store() {
        LocalExploratoryBrowserProperties properties = new LocalExploratoryBrowserProperties(
                true, temporary, null, null, null, 0, true,
                "http://127.0.0.1:8080/", Duration.ofMinutes(5));
        return new SanitizedExploratoryArtifactStore(
                properties, new ObjectMapper().findAndRegisterModules());
    }

    private void assertInvalidEntry(
            SanitizedExploratoryArtifactStore store,
            EvidenceKind kind,
            String schema,
            Object entry
    ) {
        byte[] bytes = json(Map.of("schemaVersion", schema, "entries", List.of(entry)));
        assertThrows(IllegalArgumentException.class, () -> store.persist(
                UUID.randomUUID(), kind, bytes, Instant.now()));
    }

    private byte[] json(Object value) {
        try {
            return new ObjectMapper().writeValueAsBytes(value);
        } catch (Exception error) {
            throw new AssertionError(error);
        }
    }

    private byte[] png() {
        try {
            BufferedImage image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            if (!ImageIO.write(image, "png", output)) throw new AssertionError("PNG writer missing");
            return output.toByteArray();
        } catch (Exception error) {
            throw new AssertionError(error);
        }
    }

    private void assertPngRejected(SanitizedExploratoryArtifactStore store, byte[] bytes) {
        assertThrows(IllegalArgumentException.class, () -> invoke(
                store, "validatePng", new Class<?>[]{byte[].class}, bytes));
    }

    private int asciiIndex(byte[] bytes, String value) {
        byte[] expected = value.getBytes(StandardCharsets.US_ASCII);
        for (int index = 0; index <= bytes.length - expected.length; index++) {
            boolean match = true;
            for (int offset = 0; offset < expected.length; offset++) {
                if (bytes[index + offset] != expected[offset]) {
                    match = false;
                    break;
                }
            }
            if (match) return index;
        }
        throw new AssertionError("Missing PNG chunk " + value);
    }

    private byte[] structurallyValidButUndecodablePng() {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            bytes.write(new byte[]{(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a});
            writeChunk(bytes, "IHDR", new byte[13]);
            writeChunk(bytes, "IDAT", new byte[0]);
            writeChunk(bytes, "IEND", new byte[0]);
            return bytes.toByteArray();
        } catch (Exception error) {
            throw new AssertionError(error);
        }
    }

    private void writeChunk(ByteArrayOutputStream output, String type, byte[] data) throws Exception {
        java.io.DataOutputStream stream = new java.io.DataOutputStream(output);
        stream.writeInt(data.length);
        stream.write(type.getBytes(StandardCharsets.US_ASCII));
        stream.write(data);
        stream.writeInt(0);
    }

    private JsonNode text(String value) {
        return JsonNodeFactory.instance.textNode(value);
    }

    private JsonNode number(int value) {
        return JsonNodeFactory.instance.numberNode(value);
    }

    private boolean bool(SanitizedExploratoryArtifactStore store, String method, Object... arguments) {
        Class<?>[] types = switch (method) {
            case "safeToken" -> new Class<?>[]{JsonNode.class, int.class};
            case "boundedInteger" -> new Class<?>[]{JsonNode.class, int.class, int.class};
            default -> new Class<?>[]{JsonNode.class};
        };
        return invoke(store, method, types, arguments);
    }

    private BrowserArtifactClaim copy(
            BrowserArtifactClaim source,
            UUID id,
            String ref,
            long size,
            String sourceHash,
            String safeHash,
            String scannerHash,
            SanitizationStatus status
    ) {
        return new BrowserArtifactClaim(
                id, source.kind(), ref, sourceHash, safeHash, size, status, scannerHash, source.capturedAt());
    }

    @SuppressWarnings("unchecked")
    private <T> T invoke(
            SanitizedExploratoryArtifactStore store,
            String methodName,
            Class<?>[] parameterTypes,
            Object... arguments
    ) {
        try {
            Method method = SanitizedExploratoryArtifactStore.class.getDeclaredMethod(methodName, parameterTypes);
            method.setAccessible(true);
            return (T) method.invoke(store, arguments);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof RuntimeException runtimeException) throw runtimeException;
            throw new AssertionError(error.getCause());
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }
}
