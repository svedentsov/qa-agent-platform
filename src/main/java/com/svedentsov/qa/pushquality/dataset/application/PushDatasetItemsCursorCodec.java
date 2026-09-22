package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery.SortDirection;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetItemsQuery.SortField;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * A canonical, scope-bound continuation token. It is deliberately opaque to
 * clients and carries no item input or oracle data. Authorization and the
 * complete query predicate are always re-applied by the SQL compiler.
 */
public final class PushDatasetItemsCursorCodec {

    private static final String VERSION = "v1";
    private static final Pattern FINGERPRINT = Pattern.compile("[0-9a-f]{64}");
    private static final Base64.Encoder ENCODER =
        Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private PushDatasetItemsCursorCodec() {
    }

    public static String encode(CursorPosition position) {
        Objects.requireNonNull(position, "position");
        String encoded = String.join(
            ".",
            VERSION,
            component(position.queryFingerprint()),
            position.sortField().name(),
            position.sortDirection().name(),
            component(position.sortValue()),
            position.itemId().toString()
        );
        if (encoded.length() > PushDatasetItemsQuery.MAX_CURSOR_CHARS) {
            throw invalid("PUSH_DATASET_QUERY_CURSOR_INVALID");
        }
        return encoded;
    }

    public static CursorPosition decode(String cursor) {
        if (cursor == null || cursor.isBlank()
            || cursor.length() > PushDatasetItemsQuery.MAX_CURSOR_CHARS) {
            throw invalid("PUSH_DATASET_QUERY_CURSOR_INVALID");
        }
        try {
            String[] parts = cursor.split("\\.", -1);
            if (parts.length != 6 || !VERSION.equals(parts[0])) {
                throw invalid("PUSH_DATASET_QUERY_CURSOR_INVALID");
            }
            return new CursorPosition(
                decodeComponent(parts[1]),
                SortField.valueOf(parts[2].toUpperCase(Locale.ROOT)),
                SortDirection.valueOf(parts[3].toUpperCase(Locale.ROOT)),
                decodeComponent(parts[4]),
                UUID.fromString(parts[5])
            );
        } catch (PushDatasetItemsQuery.ValidationException error) {
            throw error;
        } catch (RuntimeException error) {
            throw invalid("PUSH_DATASET_QUERY_CURSOR_INVALID");
        }
    }

    public record CursorPosition(
        String queryFingerprint,
        SortField sortField,
        SortDirection sortDirection,
        String sortValue,
        UUID itemId
    ) {
        public CursorPosition {
            if (queryFingerprint == null
                || !FINGERPRINT.matcher(queryFingerprint).matches()) {
                throw invalid("PUSH_DATASET_QUERY_CURSOR_INVALID");
            }
            Objects.requireNonNull(sortField, "sortField");
            Objects.requireNonNull(sortDirection, "sortDirection");
            if (sortValue == null
                || sortValue.length() > PushDatasetItemsQuery.MAX_CURSOR_CHARS
                || sortValue.codePoints().anyMatch(Character::isISOControl)) {
                throw invalid("PUSH_DATASET_QUERY_CURSOR_INVALID");
            }
            Objects.requireNonNull(itemId, "itemId");
        }
    }

    private static String component(String value) {
        return ENCODER.encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String decodeComponent(String value) {
        byte[] decoded = DECODER.decode(value);
        if (!ENCODER.encodeToString(decoded).equals(value)) {
            throw invalid("PUSH_DATASET_QUERY_CURSOR_INVALID");
        }
        return new String(decoded, StandardCharsets.UTF_8);
    }

    private static PushDatasetItemsQuery.ValidationException invalid(
        String code
    ) {
        return new PushDatasetItemsQuery.ValidationException(code);
    }
}
