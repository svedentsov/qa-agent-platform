package com.svedentsov.qa.audit.query;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Mandatory server-derived scope supplied to every Audit read repository call. */
public record AuditAuthorizedScope(
        String subjectId,
        Mode mode,
        List<String> authoritySnapshot
) {

    public AuditAuthorizedScope {
        if (subjectId == null || subjectId.isBlank() || mode == null) {
            throw new IllegalArgumentException("Trusted Audit subject and scope mode are required");
        }
        subjectId = subjectId.trim();
        authoritySnapshot = (authoritySnapshot == null ? List.<String>of() : authoritySnapshot).stream()
                .filter(Objects::nonNull)
                .map(value -> value.trim().toUpperCase(Locale.ROOT))
                .filter(value -> !value.isBlank())
                .distinct()
                .sorted()
                .toList();
    }

    public static AuditAuthorizedScope instanceAdmin(String subjectId, List<String> authorities) {
        return new AuditAuthorizedScope(subjectId, Mode.INSTANCE_ADMIN, authorities);
    }

    public String canonical() {
        return "v1|" + mode + "|" + subjectId + "|" + String.join(",", authoritySnapshot);
    }

    public enum Mode {
        INSTANCE_ADMIN
    }
}
