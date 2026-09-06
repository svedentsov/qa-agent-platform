package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ConfigurableProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.IssueSeverity;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.ValidationIssue;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts;

/**
 * Validates the persisted configurable form and produces its digest.
 */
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
        if (form.scoreFormula() != null && form.scoreFormula().participatingTopLevelWeight() != 100) {
            issues.add(new ValidationIssue(
                IssueSeverity.ERROR,
                "PROFILE_SCORE_WEIGHTS_UNBALANCED",
                "scoreFormula.groups",
                "Сумма весов учитываемых групп и самостоятельных проверок должна быть равна 100%.",
                "Подтвердите перераспределение весов."
            ));
        }
        if (form.scoreFormula() != null
            && com.svedentsov.qa.pushquality.domain.numeric
                .PushScoreFormulaContracts.FORMULA_SCHEMA_VERSION.equals(
                    form.scoreFormula().schemaVersion()
                )) {
            for (int index = 0; index < form.scoreFormula().groups()
                .size(); index++) {
                var group = form.scoreFormula().groups().get(index);
                if (form.scoreFormula().isEnabled(group)
                    && Boolean.TRUE.equals(
                        group.participatesInCalculation()
                    ) && form.scoreFormula().participatingGroupWeight(
                        group.groupId()
                    ) != 100) {
                    issues.add(new ValidationIssue(
                        IssueSeverity.ERROR,
                        "PROFILE_GROUP_WEIGHTS_UNBALANCED",
                        "scoreFormula.groups[" + index + "]",
                        "Сумма весов включённых проверок в учитываемой группе должна быть равна 100%.",
                        "Подтвердите перераспределение весов проверок."
                    ));
                }
            }
        }
        if (form.enabledEvaluatorBindings().isEmpty()) {
            issues.add(new ValidationIssue(
                IssueSeverity.ERROR,
                "PROFILE_EVALUATORS_REQUIRED",
                "evaluatorBindings",
                "В профиле нет включённых проверок.",
                "Включите хотя бы одну проверку."
            ));
        }
        if (form.scoreFormula() != null && form.decisionPolicy() == null) {
            issues.add(new ValidationIssue(
                IssueSeverity.ERROR,
                "PROFILE_DECISION_POLICY_REQUIRED",
                "decisionPolicy",
                "Для числовой формулы не задана политика решения.",
                "Задайте диапазоны verdict, floor-правила и batch policy."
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
