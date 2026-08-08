package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ConfigurableProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .IssueSeverity;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .ValidationIssue;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/** Validates the persisted configurable form and produces its digest. */
@Component
public final class PushProfileDraftValidator {

    private final ObjectMapper canonicalMapper;

    @Autowired
    public PushProfileDraftValidator(ObjectMapper objectMapper) {
        Objects.requireNonNull(objectMapper, "objectMapper");
        this.canonicalMapper = objectMapper.copy()
                .configure(
                        MapperFeature.SORT_PROPERTIES_ALPHABETICALLY,
                        true
                )
                .configure(
                        SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS,
                        true
                );
    }

    public List<ValidationIssue> validate(ConfigurableProfileForm form) {
        Objects.requireNonNull(form, "form");
        List<ValidationIssue> issues = new ArrayList<>();
        if (form.evaluatorBindings().isEmpty()) {
            issues.add(new ValidationIssue(
                    IssueSeverity.ERROR,
                    "PROFILE_EVALUATORS_REQUIRED",
                    "evaluatorBindings",
                    "В профиле не выбрано ни одной проверки.",
                    "Выберите проверки и их точные версии."
            ));
        }
        return List.copyOf(issues);
    }

    public String fingerprint(ConfigurableProfileForm form) {
        Objects.requireNonNull(form, "form");
        try {
            byte[] canonical = canonicalMapper.writeValueAsBytes(form);
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical);
            return HexFormat.of().formatHex(digest);
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not fingerprint profile form",
                    error
            );
        }
    }

    public String requestFingerprint(
            String operation,
            java.util.UUID draftId,
            long revision
    ) {
        String payload = operation + ':' + draftId + ':' + revision;
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(
                            payload.getBytes(StandardCharsets.UTF_8)
                    )
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not fingerprint profile command",
                    error
            );
        }
    }
}
