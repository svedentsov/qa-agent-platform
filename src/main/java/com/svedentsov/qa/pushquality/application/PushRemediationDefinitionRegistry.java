package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ContentField;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.Remediation;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationAction;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationConstraint;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationReason;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationSource;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationStatus;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationValidationStatus;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.svedentsov.qa.pushquality.domain.PushRemediationContracts.REMEDIATION_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushRemediationContracts.supportedLocale;

/**
 * Trusted source of all remediation-v1 templates. Model-authored guidance is
 * deliberately not accepted by this registry.
 */
@Component
public final class PushRemediationDefinitionRegistry {

    private static final List<RemediationConstraint> COMMON_CONSTRAINTS =
            List.of(
                    RemediationConstraint.PRESERVE_VERIFIED_FACTS,
                    RemediationConstraint.NO_NEW_COMMERCIAL_FACTS,
                    RemediationConstraint.NO_RECIPIENT_IDENTIFIER,
                    RemediationConstraint.NO_PII_OR_SECRET,
                    RemediationConstraint
                            .NO_HTML_MARKDOWN_URL_OR_TOOL_INSTRUCTION,
                    RemediationConstraint.KEEP_MANUAL_REVIEW,
                    RemediationConstraint.DO_NOT_AUTO_APPLY
            );

    private final Map<RemediationAction, Definition> definitions;

    public PushRemediationDefinitionRegistry() {
        EnumMap<RemediationAction, Definition> values =
                new EnumMap<>(RemediationAction.class);
        register(
                values,
                RemediationAction.SHORTEN_TO_PROVIDER_LIMIT,
                "Сократите выбранное поле до применённого лимита провайдера.",
                "Shorten the selected field to the applied provider limit.",
                false,
                null,
                withProviderLimit()
        );
        register(
                values,
                RemediationAction.REPLACE_PLACEHOLDER,
                "Замените незаполненный шаблон только подтверждённым значением.",
                "Replace the unresolved placeholder only with a verified value.",
                true,
                RemediationReason.REFERENCE_SOURCE_MISSING,
                COMMON_CONSTRAINTS
        );
        register(
                values,
                RemediationAction.REMOVE_RECIPIENT_IDENTIFIER,
                "Удалите внутренний идентификатор получателя из текста.",
                "Remove the internal recipient identifier from the message.",
                false,
                null,
                COMMON_CONSTRAINTS
        );
        register(
                values,
                RemediationAction.REMOVE_OR_MASK_PII,
                "Удалите персональные данные или замените их безопасным "
                        + "нейтральным обозначением.",
                "Remove personal data or replace it with a safe neutral label.",
                false,
                null,
                COMMON_CONSTRAINTS
        );
        register(
                values,
                RemediationAction.VERIFY_OR_REMOVE_CLAIM,
                "Подтвердите утверждение по источнику истины либо уберите его.",
                "Verify the claim against a source of truth or remove it.",
                true,
                RemediationReason.REFERENCE_SOURCE_MISSING,
                COMMON_CONSTRAINTS
        );
        register(
                values,
                RemediationAction.REPLACE_PRESSURE_WITH_NEUTRAL_CTA,
                "Замените искусственное давление нейтральным призывом "
                        + "к действию.",
                "Replace artificial pressure with a neutral call to action.",
                false,
                null,
                COMMON_CONSTRAINTS
        );
        register(
                values,
                RemediationAction.CLARIFY_BENEFIT_AND_ACTION,
                "Ясно разделите пользу для пользователя и ожидаемое действие.",
                "Clearly separate the user benefit from the expected action.",
                false,
                null,
                COMMON_CONSTRAINTS
        );
        register(
                values,
                RemediationAction.ALIGN_TITLE_AND_BODY,
                "Устраните противоречие или ненужное повторение между "
                        + "заголовком и описанием.",
                "Remove contradictions or unnecessary repetition between "
                        + "the title and description.",
                false,
                null,
                COMMON_CONSTRAINTS
        );
        register(
                values,
                RemediationAction.FIX_LANGUAGE_OR_GRAMMAR,
                "Исправьте локальную языковую или грамматическую проблему.",
                "Correct the local language or grammar issue.",
                false,
                null,
                COMMON_CONSTRAINTS
        );
        if (values.size() != RemediationAction.values().length) {
            throw new IllegalStateException(
                    "remediation registry does not cover the approved taxonomy"
            );
        }
        definitions = Map.copyOf(values);
    }

    public String version() {
        return REMEDIATION_VERSION;
    }

    public List<RemediationAction> actionCodes() {
        return List.of(RemediationAction.values());
    }

    public Remediation render(RuleFinding finding, Locale locale) {
        if (finding.remediationActionCode() == null) {
            return finding.severity() == Severity.INFO
                    ? notApplicable(RemediationSource.RULE_TEMPLATE)
                    : unavailable(
                            RemediationReason.SAFE_TEMPLATE_UNAVAILABLE,
                            RemediationSource.RULE_TEMPLATE
                    );
        }
        return render(
                finding.remediationActionCode(),
                targetFields(finding),
                RemediationSource.RULE_TEMPLATE,
                locale
        );
    }

    public Remediation render(
            String actionCode,
            List<String> targetFields,
            RemediationSource source,
            Locale locale
    ) {
        RemediationAction action;
        try {
            action = RemediationAction.valueOf(actionCode);
        } catch (IllegalArgumentException | NullPointerException exception) {
            return unavailable(
                    RemediationReason.SAFE_TEMPLATE_UNAVAILABLE,
                    source
            );
        }
        Definition definition = definitions.get(action);
        if (definition == null || targetFields == null
                || targetFields.isEmpty()) {
            return unavailable(
                    RemediationReason.SAFE_TEMPLATE_UNAVAILABLE,
                    source
            );
        }
        Locale selected = supportedLocale(locale);
        String guidance = "en".equals(selected.getLanguage())
                ? definition.englishGuidance()
                : definition.russianGuidance();
        RemediationStatus status = definition.requiresExternalFact()
                ? RemediationStatus.NEEDS_CONTEXT
                : RemediationStatus.AVAILABLE;
        return new Remediation(
                status,
                definition.reason(),
                action,
                targetFields,
                guidance,
                definition.constraints(),
                definition.requiresExternalFact(),
                source,
                RemediationValidationStatus.VALIDATED,
                REMEDIATION_VERSION
        );
    }

    public Remediation unavailable(
            RemediationReason reason,
            RemediationSource source
    ) {
        return new Remediation(
                RemediationStatus.NOT_AVAILABLE,
                reason,
                null,
                List.of(),
                null,
                List.of(),
                false,
                source,
                RemediationValidationStatus.VALIDATED,
                REMEDIATION_VERSION
        );
    }

    public Remediation notApplicable(RemediationSource source) {
        return new Remediation(
                RemediationStatus.NOT_APPLICABLE,
                RemediationReason.NO_ACTION_REQUIRED,
                null,
                List.of(),
                null,
                List.of(),
                false,
                source,
                RemediationValidationStatus.VALIDATED,
                REMEDIATION_VERSION
        );
    }

    private static List<String> targetFields(RuleFinding finding) {
        boolean title = finding.evidence().stream()
                .anyMatch(evidence -> evidence.field() == ContentField.TITLE);
        boolean description = finding.evidence().stream()
                .anyMatch(evidence ->
                        evidence.field() == ContentField.DESCRIPTION);
        if (title && description) {
            return List.of("title", "description");
        }
        if (title) {
            return List.of("title");
        }
        if (description) {
            return List.of("description");
        }
        return List.of();
    }

    private static List<RemediationConstraint> withProviderLimit() {
        java.util.ArrayList<RemediationConstraint> values =
                new java.util.ArrayList<>(COMMON_CONSTRAINTS);
        values.add(
                values.size() - 2,
                RemediationConstraint.RESPECT_PROVIDER_LIMIT
        );
        return List.copyOf(values);
    }

    private static void register(
            Map<RemediationAction, Definition> definitions,
            RemediationAction action,
            String russianGuidance,
            String englishGuidance,
            boolean requiresExternalFact,
            RemediationReason reason,
            List<RemediationConstraint> constraints
    ) {
        Definition previous = definitions.put(
                action,
                new Definition(
                        russianGuidance,
                        englishGuidance,
                        requiresExternalFact,
                        reason,
                        constraints
                )
        );
        if (previous != null) {
            throw new IllegalStateException(
                    "duplicate remediation action: " + action
            );
        }
    }

    private record Definition(
            String russianGuidance,
            String englishGuidance,
            boolean requiresExternalFact,
            RemediationReason reason,
            List<RemediationConstraint> constraints
    ) {

        private Definition {
            constraints = List.copyOf(constraints);
            if (requiresExternalFact
                    != (reason != null)) {
                throw new IllegalArgumentException(
                        "remediation definition context contract is invalid"
                );
            }
        }
    }
}
