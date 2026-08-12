package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.RuleMechanism;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Server-owned identities for mandatory checks that are not configurable
 * profile evaluators.
 */
public final class PushPackagedEvaluatorRegistry {

    public static final String VERSION = "push-system-evaluator-registry-v1";

    /**
     * Checks that are always executed by deterministic, corpus or reference
     * engines. They deliberately stay outside evaluator profile bindings.
     */
    private static final List<SystemDefinition> SYSTEM_DEFINITIONS = List.of(
        system("UNRESOLVED_PLACEHOLDER", "CONTENT_INTEGRITY",
            "Незаполненный плейсхолдер",
            "Выявляет незаполненные плейсхолдеры шаблона.",
            RuleMechanism.DETERMINISTIC),
        system("UNICODE_INTEGRITY_VIOLATION", "CONTENT_INTEGRITY",
            "Целостность Unicode",
            "Выявляет небезопасные символы Unicode в содержимом.",
            RuleMechanism.DETERMINISTIC),
        system("PROVIDER_HARD_LIMIT_EXCEEDED", "PROVIDER_CONSTRAINTS",
            "Превышение жёсткого лимита провайдера",
            "Выявляет содержимое, превышающее жёсткий лимит провайдера.",
            RuleMechanism.DETERMINISTIC),
        system("PROVIDER_SAFE_ZONE_EXCEEDED", "PROVIDER_CONSTRAINTS",
            "Выход за безопасную зону провайдера",
            "Предупреждает, когда содержимое выходит за безопасную зону "
                + "провайдера.",
            RuleMechanism.DETERMINISTIC),
        system("RECIPIENT_ID_EXPOSED", "PRIVACY",
            "Раскрытие идентификатора получателя",
            "Выявляет идентификатор получателя в содержимом push-сообщения.",
            RuleMechanism.DETERMINISTIC),
        system("PII_CONFIRMED", "PRIVACY",
            "Подтверждённые персональные данные",
            "Выявляет подтверждённые персональные данные в содержимом.",
            RuleMechanism.DETERMINISTIC),
        system("PII_CANDIDATE", "PRIVACY",
            "Возможные персональные данные",
            "Помечает возможное раскрытие персональных данных для проверки.",
            RuleMechanism.DETERMINISTIC),
        system("SECRET_EXPOSED", "PRIVACY", "Раскрытие секретных данных",
            "Выявляет учётные данные и другие потенциально секретные сведения.",
            RuleMechanism.DETERMINISTIC),
        system("EXACT_CONTENT_DUPLICATE", "CORPUS_INTEGRITY",
            "Точный дубликат содержимого",
            "Выявляет дубликаты нормализованного содержимого push-сообщений "
                + "в одном запуске.",
            RuleMechanism.DETERMINISTIC),
        system("DUPLICATE_RECIPIENT", "CORPUS_INTEGRITY",
            "Повторная отправка получателю",
            "Выявляет повторную доставку одному получателю в одном запуске.",
            RuleMechanism.DETERMINISTIC),
        reference("BRAND_GUIDE_FORBIDDEN_PHRASE", "BRAND_GUIDELINES",
            "Запрещённая фраза по бренд-гайду"),
        reference("TERMINOLOGY_DENYLIST_MATCH", "TERMINOLOGY",
            "Запрещённый термин"),
        reference("PRODUCT_CATALOG_INACTIVE_REFERENCE", "PRODUCT_REFERENCE",
            "Неактивный товар в каталоге"),
        reference("PRODUCT_AVAILABILITY_MISMATCH", "PRODUCT_REFERENCE",
            "Несоответствие доступности товара"),
        reference("PRODUCT_PRICE_MISMATCH", "PRODUCT_REFERENCE",
            "Несоответствие цены товара"),
        reference("PROMOTION_MINIMUM_ORDER_MISMATCH", "PROMOTION_REFERENCE",
            "Несоответствие минимальной суммы заказа по акции"),
        reference("PROMOTION_PRODUCT_MISMATCH", "PROMOTION_REFERENCE",
            "Несоответствие товара условиям акции"),
        reference("PROMOTION_NOT_EFFECTIVE", "PROMOTION_REFERENCE",
            "Упоминание неактивной акции"),
        reference("PROMOTION_DISCOUNT_MISMATCH", "PROMOTION_REFERENCE",
            "Несоответствие скидки по акции"),
        reference("PROMOTION_QUALIFIER_MISSING", "PROMOTION_REFERENCE",
            "Не указано обязательное условие акции"),
        reference("ELIGIBILITY_QUALIFIER_MISSING", "ELIGIBILITY_REFERENCE",
            "Не указано условие участия"),
        reference("CAMPAIGN_OBJECTIVE_CTA_MISSING", "CAMPAIGN_OBJECTIVE",
            "Нет призыва к действию для цели кампании"),
        reference("CAMPAIGN_OBJECTIVE_CLAIM_NOT_ALLOWED", "CAMPAIGN_OBJECTIVE",
            "Недопустимое утверждение для цели кампании"),
        reference("DELIVERY_SLA_MISMATCH", "DELIVERY_REFERENCE",
            "Несоответствие срока доставки"),
        reference("DELIVERY_FEE_MISMATCH", "DELIVERY_REFERENCE",
            "Неверное утверждение о бесплатной доставке"),
        reference("DELIVERY_FEE_AMOUNT_MISMATCH", "DELIVERY_REFERENCE",
            "Несоответствие стоимости доставки"),
        reference("DELIVERY_SLA_QUALIFIER_MISSING", "DELIVERY_REFERENCE",
            "Не указано обязательное условие доставки")
    );
    private static final Map<String, SystemDefinition> SYSTEM_BY_CODE =
        SYSTEM_DEFINITIONS.stream().collect(Collectors.toUnmodifiableMap(
            SystemDefinition::evaluatorCode,
            definition -> definition
        ));

    private PushPackagedEvaluatorRegistry() {
    }

    public static List<SystemDefinition> systemDefinitions() {
        return SYSTEM_DEFINITIONS;
    }

    public static Optional<SystemDefinition> findSystem(String evaluatorCode) {
        return Optional.ofNullable(SYSTEM_BY_CODE.get(evaluatorCode));
    }

    private static SystemDefinition system(
        String evaluatorCode,
        String familyCode,
        String label,
        String description,
        RuleMechanism mechanism
    ) {
        return new SystemDefinition(
            evaluatorCode,
            familyCode,
            label,
            description,
            mechanism,
            digest(evaluatorCode, familyCode, mechanism.name(),
                "MANDATORY_SYSTEM")
        );
    }

    private static SystemDefinition reference(
        String evaluatorCode,
        String familyCode,
        String label
    ) {
        return system(
            evaluatorCode,
            familyCode,
            label,
            "Сверяет утверждение с неизменяемым снимком источника истины.",
            RuleMechanism.REFERENCE_CONTEXT
        );
    }

    private static String digest(String... values) {
        try {
            String value = String.join("\n", values);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not digest system evaluator",
                error
            );
        }
    }

    private static String machineCode(
        String value,
        String field,
        int maximum
    ) {
        String normalized = required(value, field, maximum);
        if (!normalized.matches("[A-Z][A-Z0-9_]*")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    private static String required(
        String value,
        String field,
        int maximum
    ) {
        String normalized = Objects.requireNonNull(value, field).trim();
        if (normalized.isEmpty() || normalized.length() > maximum) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    /**
     * Immutable catalog identity for an always-on non-profile evaluator.
     */
    public record SystemDefinition(
        String evaluatorCode,
        String familyCode,
        String label,
        String description,
        RuleMechanism mechanism,
        String definitionDigest
    ) {

        public SystemDefinition {
            evaluatorCode = machineCode(evaluatorCode, "evaluatorCode", 120);
            familyCode = machineCode(familyCode, "familyCode", 80);
            label = required(label, "label", 200);
            description = required(description, "description", 2000);
            mechanism = Objects.requireNonNull(mechanism, "mechanism");
            if (mechanism != RuleMechanism.DETERMINISTIC
                && mechanism != RuleMechanism.REFERENCE_CONTEXT) {
                throw new IllegalArgumentException(
                    "system evaluator mechanism is invalid"
                );
            }
            if (!definitionDigest.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                    "definitionDigest is invalid"
                );
            }
        }
    }
}
