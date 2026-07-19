package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditEventDefinition;
import com.svedentsov.qa.audit.domain.AuditValidationException;
import com.svedentsov.qa.shared.privacy.SensitiveValueRedactor;

import java.lang.reflect.Array;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Strict Audit boundary layered on the existing recursive runtime redactor. */
public final class AuditPayloadSanitizer {

    private static final int MAX_DEPTH = 6;
    private static final int MAX_COLLECTION_SIZE = 200;
    private static final int MAX_KEY_LENGTH = 100;

    public SanitizedPayload sanitize(
            Object changes,
            Map<String, Object> metadata,
            AuditEventDefinition definition
    ) {
        validateChanges(changes, definition);
        inspect(changes, "changes", 0);
        inspect(metadata, "metadata", 0);

        @SuppressWarnings("unchecked")
        Map<String, Object> sanitizedMetadata = (Map<String, Object>) SensitiveValueRedactor.redactValue(metadata);
        Object sanitizedChanges = SensitiveValueRedactor.redactValue(changes);
        boolean redacted = !Objects.equals(changes, sanitizedChanges)
                || !Objects.equals(metadata, sanitizedMetadata);
        return new SanitizedPayload(sanitizedChanges, sanitizedMetadata, redacted);
    }

    private void validateChanges(Object changes, AuditEventDefinition definition) {
        if (changes == null || (changes instanceof Collection<?> collection && collection.isEmpty())) {
            return;
        }
        if (!(changes instanceof Collection<?>)) {
            fail("AUDIT_CHANGES_INVALID", "changes must be an array of allowlisted field diffs");
        }
        Collection<?> collection = (Collection<?>) changes;
        for (Object item : collection) {
            if (!(item instanceof Map<?, ?>)) {
                fail("AUDIT_CHANGES_INVALID", "each changes item must be an object");
            }
            Map<?, ?> diff = (Map<?, ?>) item;
            Object field = diff.get("field");
            if (!(field instanceof String fieldName)
                    || !definition.allowedChangeFields().contains(fieldName)) {
                fail("AUDIT_CHANGE_FIELD_NOT_ALLOWED", "changes contains a field outside the event allowlist");
            }
            for (Object key : diff.keySet()) {
                if (!(key instanceof String keyName)
                        || !Set.of("field", "before", "after", "added", "removed").contains(keyName)) {
                    fail("AUDIT_CHANGES_INVALID", "changes contains an unsupported diff property");
                }
            }
            boolean scalarDiff = diff.containsKey("before") || diff.containsKey("after");
            boolean collectionDiff = diff.containsKey("added") || diff.containsKey("removed");
            if (scalarDiff == collectionDiff) {
                fail("AUDIT_CHANGES_INVALID", "changes must use either before/after or added/removed");
            }
        }
    }

    private void inspect(Object value, String path, int depth) {
        if (value == null) {
            return;
        }
        if (depth > MAX_DEPTH) {
            fail("AUDIT_PAYLOAD_DEPTH_EXCEEDED", path + " exceeds maximum depth " + MAX_DEPTH);
        }
        if (value instanceof Map<?, ?> map) {
            if (map.size() > MAX_COLLECTION_SIZE) {
                fail("AUDIT_PAYLOAD_SIZE_EXCEEDED", path + " has too many fields");
            }
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!(entry.getKey() instanceof String)) {
                    fail("AUDIT_PAYLOAD_KEY_INVALID", path + " contains an invalid key");
                }
                String key = (String) entry.getKey();
                if (key.isBlank() || key.length() > MAX_KEY_LENGTH) {
                    fail("AUDIT_PAYLOAD_KEY_INVALID", path + " contains an invalid key");
                }
                if (forbiddenKey(key)) {
                    fail("AUDIT_FORBIDDEN_FIELD", path + " contains forbidden field " + key);
                }
                inspect(entry.getValue(), path + "." + key, depth + 1);
            }
            return;
        }
        if (value instanceof Collection<?> collection) {
            if (collection.size() > MAX_COLLECTION_SIZE) {
                fail("AUDIT_PAYLOAD_SIZE_EXCEEDED", path + " has too many items");
            }
            int index = 0;
            for (Object item : collection) {
                inspect(item, path + "[" + index++ + "]", depth + 1);
            }
            return;
        }
        if (value.getClass().isArray()) {
            int length = Array.getLength(value);
            if (length > MAX_COLLECTION_SIZE) {
                fail("AUDIT_PAYLOAD_SIZE_EXCEEDED", path + " has too many array items");
            }
            for (int index = 0; index < length; index++) {
                inspect(Array.get(value, index), path + "[" + index + "]", depth + 1);
            }
            return;
        }
        if (!(value instanceof String || value instanceof Number || value instanceof Boolean
                || value instanceof Enum<?>)) {
            fail("AUDIT_PAYLOAD_TYPE_INVALID", path + " contains unsupported type "
                    + value.getClass().getSimpleName());
        }
    }

    private boolean forbiddenKey(String key) {
        String normalized = key.replace("_", "")
                .replace("-", "")
                .toLowerCase(Locale.ROOT);
        if (List.of(
                "content", "rawcontent", "prompt", "rawprompt", "response", "answer",
                "password", "passwd", "secret", "credential", "authorization", "apikey",
                "accesstoken", "refreshtoken", "idtoken", "cookie", "setcookie", "csrf",
                "connectionstring"
        ).contains(normalized)) {
            return true;
        }
        return normalized.contains("password")
                || normalized.contains("secret")
                || normalized.contains("credential")
                || normalized.matches(".*(?:access|refresh|id)?token$");
    }

    private void fail(String code, String message) {
        throw new AuditValidationException(code, message);
    }

    public record SanitizedPayload(
            Object changes,
            Map<String, Object> metadata,
            boolean redacted
    ) {
    }
}
