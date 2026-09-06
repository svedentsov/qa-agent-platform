package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Objects;

/** The single normalized-content representation persisted in PostgreSQL. No file envelopes. */
public final class PushNormalizedContentCodec {
    private static final byte[] MAGIC = {'P', 'Q', 'N', 'R', 2};

    private PushNormalizedContentCodec() { }

    public static byte[] encode(NormalizedContent content) throws IOException {
        Objects.requireNonNull(content, "content");
        var bytes = new ByteArrayOutputStream();
        try (var output = new DataOutputStream(bytes)) {
            output.write(MAGIC);
            write(output, content.title());
            write(output, content.description());
            write(output, Objects.toString(content.insightTitle(), ""));
            write(output, Objects.toString(content.insightDescription(), ""));
        }
        return bytes.toByteArray();
    }

    public static NormalizedContent decode(InputStream source) throws IOException {
        var input = new DataInputStream(Objects.requireNonNull(source, "source"));
        if (!MessageDigest.isEqual(MAGIC, input.readNBytes(MAGIC.length))) {
            throw new IllegalStateException("NORMALIZED_CONTENT_SCHEMA_INVALID");
        }
        var content = new NormalizedContent(read(input), read(input), read(input), read(input));
        if (input.read() != -1) {
            throw new IllegalStateException("NORMALIZED_CONTENT_TRAILING_DATA");
        }
        return content;
    }

    private static void write(DataOutputStream output, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > ApacheCommonsPushCsvParser.MAX_FIELD_BYTES) {
            throw new IllegalArgumentException("NORMALIZED_CONTENT_FIELD_TOO_LARGE");
        }
        output.writeInt(bytes.length);
        output.write(bytes);
    }

    private static String read(DataInputStream input) throws IOException {
        int length = input.readInt();
        if (length < 0 || length > ApacheCommonsPushCsvParser.MAX_FIELD_BYTES) {
            throw new IllegalStateException("NORMALIZED_CONTENT_FIELD_LENGTH_INVALID");
        }
        byte[] bytes = input.readNBytes(length);
        if (bytes.length != length) {
            throw new IllegalStateException("NORMALIZED_CONTENT_TRUNCATED");
        }
        return StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString();
    }
}
