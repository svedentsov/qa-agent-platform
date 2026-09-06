package com.svedentsov.qa.pushquality.domain;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Breaking v2 input contract for one insight-aware push candidate.
 */
public final class PushCandidateInputContract {

    public static final String SCHEMA_VERSION = "push-candidate-row-v2";
    public static final String ID = "id";
    public static final String INSIGHT_TITLE = "insight_title";
    public static final String INSIGHT_DESCRIPTION = "insight_description";
    public static final String PUSH_TITLE = "push_title";
    public static final String PUSH_TEXT = "push_text";
    public static final List<String> REQUIRED_HEADERS = List.of(
        PUSH_TITLE,
        PUSH_TEXT
    );
    public static final List<String> OPTIONAL_HEADERS = List.of(
        ID,
        INSIGHT_TITLE,
        INSIGHT_DESCRIPTION
    );
    public static final List<String> CANONICAL_HEADERS = List.of(
        ID,
        INSIGHT_TITLE,
        INSIGHT_DESCRIPTION,
        PUSH_TITLE,
        PUSH_TEXT
    );
    public static final int MAX_ID_BYTES = 128;
    public static final int MAX_INSIGHT_TITLE_CODE_POINTS = 160;
    public static final int MAX_INSIGHT_TITLE_BYTES = 1_024;
    public static final int MAX_INSIGHT_DESCRIPTION_CODE_POINTS = 2_000;
    public static final int MAX_INSIGHT_DESCRIPTION_BYTES = 8_192;

    private PushCandidateInputContract() {
    }

    public static String canonicalHeader(String header) {
        if (header == null) {
            return "";
        }
        String trimmed = header.trim();
        for (int index = 0; index < trimmed.length(); index++) {
            if (trimmed.charAt(index) > 0x7f) {
                return trimmed;
            }
        }
        return trimmed.toLowerCase(Locale.ROOT);
    }

    public static void validateId(String value, long rowNumber) {
        if (value == null || value.isEmpty()) {
            return;
        }
        if (!value.equals(value.strip())) {
            throw contract(
                "USER_ID_SURROUNDING_WHITESPACE",
                "Field id has surrounding whitespace at record " + rowNumber
            );
        }
        int byteLength = utf8Length(value);
        if (byteLength < 1 || byteLength > MAX_ID_BYTES) {
            throw contract(
                "USER_ID_LENGTH_INVALID",
                "Field id exceeds its byte limit at record " + rowNumber
            );
        }
        if (value.codePoints().anyMatch(PushCandidateInputContract::isControl)) {
            throw contract(
                "USER_ID_CONTROL_CHARACTER",
                "Field id contains a control character at record " + rowNumber
            );
        }
    }

    public static void validateInsightTitle(String value, long rowNumber) {
        if (value == null) {
            return;
        }
        validateText(
            value,
            INSIGHT_TITLE,
            rowNumber,
            MAX_INSIGHT_TITLE_CODE_POINTS,
            MAX_INSIGHT_TITLE_BYTES
        );
    }

    public static void validateInsightDescription(String value, long rowNumber) {
        if (value == null) {
            return;
        }
        validateText(
            value,
            INSIGHT_DESCRIPTION,
            rowNumber,
            MAX_INSIGHT_DESCRIPTION_CODE_POINTS,
            MAX_INSIGHT_DESCRIPTION_BYTES
        );
    }

    public static void validateInsightPair(
        String insightTitle,
        String insightDescription,
        long rowNumber
    ) {
        boolean hasTitle = insightTitle != null && !insightTitle.isBlank();
        boolean hasDescription = insightDescription != null
            && !insightDescription.isBlank();
        if (hasTitle != hasDescription) {
            throw contract(
                "INSIGHT_PAIR_INCOMPLETE",
                "Fields insight_title and insight_description must both be "
                    + "filled or both be empty at record " + rowNumber
            );
        }
        if (!hasTitle) {
            return;
        }
        validateInsightTitle(insightTitle, rowNumber);
        validateInsightDescription(insightDescription, rowNumber);
    }

    public static void validatePushText(
        String value,
        String field,
        long rowNumber,
        int maxBytes
    ) {
        validateText(value, field, rowNumber, Integer.MAX_VALUE, maxBytes);
    }

    public static String normalizedText(String value) {
        return Normalizer.normalize(Objects.requireNonNull(value, "value"), Normalizer.Form.NFC);
    }

    public static String normalizedOptionalText(String value) {
        return value == null || value.isBlank() ? null : normalizedText(value);
    }

    /** Normalize an already validated CSV row identically in ingestion and preview. */
    public static PushIngestionContracts.NormalizedContent normalizedContent(
        PushEvaluationContracts.CsvRow row
    ) {
        Objects.requireNonNull(row, "row");
        return new PushIngestionContracts.NormalizedContent(
            normalizedText(row.pushTitle()), normalizedText(row.pushText()),
            normalizedOptionalText(row.insightTitle()),
            normalizedOptionalText(row.insightDescription())
        );
    }

    /**
     * A transient duplicate key. It deliberately includes the exact opaque id,
     * but only the resulting digest is retained by parser state.
     */
    public static String duplicateCandidateKey(
        String id,
        String insightTitle,
        String insightDescription,
        String pushTitle,
        String pushText
    ) {
        MessageDigest digest = sha256();
        update(digest, SCHEMA_VERSION);
        updateNullable(digest, ID, id);
        updateNullable(
            digest,
            INSIGHT_TITLE,
            normalizedOptionalText(insightTitle)
        );
        updateNullable(
            digest,
            INSIGHT_DESCRIPTION,
            normalizedOptionalText(insightDescription)
        );
        updateNullable(digest, PUSH_TITLE, normalizedText(pushTitle));
        updateNullable(digest, PUSH_TEXT, normalizedText(pushText));
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void validateText(
        String value,
        String field,
        long rowNumber,
        int maxCodePoints,
        int maxBytes
    ) {
        if (value == null || value.isBlank()) {
            throw contract(
                "CSV_REQUIRED_VALUE",
                "Required field " + field + " is blank at record " + rowNumber
            );
        }
        if (value.codePointCount(0, value.length()) > maxCodePoints
            || utf8Length(value) > maxBytes) {
            throw contract(
                "CSV_FIELD_LIMIT",
                "Field " + field + " exceeds its limit at record " + rowNumber
            );
        }
    }

    private static boolean isControl(int codePoint) {
        return Character.isISOControl(codePoint)
            || Character.getType(codePoint) == Character.FORMAT;
    }

    private static int utf8Length(String value) {
        return value.getBytes(StandardCharsets.UTF_8).length;
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static void update(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
        digest.update(bytes);
    }

    private static void updateNullable(
        MessageDigest digest,
        String field,
        String value
    ) {
        update(digest, field);
        update(digest, value == null ? "ABSENT" : "PRESENT");
        if (value != null) {
            update(digest, value);
        }
    }

    private static PushCsvContractException contract(String code, String message) {
        return new PushCsvContractException(code, message);
    }
}
