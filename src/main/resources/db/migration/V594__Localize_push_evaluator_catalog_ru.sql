-- Keep machine-readable evaluator codes and families stable while aligning
-- the human-readable catalog copy with the Russian Push Quality workspace.
--
-- Only shipped legacy values are replaced. Project-specific wording remains
-- untouched even when it belongs to a packaged evaluator definition.

WITH localized_evaluator_copy (
    evaluator_code,
    legacy_label,
    localized_label,
    legacy_description,
    localized_description
) AS (
    VALUES
        (
            'UNRESOLVED_PLACEHOLDER',
            'Unresolved placeholder',
            'Незаполненный плейсхолдер',
            'Detects unresolved template placeholders.',
            'Выявляет незаполненные плейсхолдеры шаблона.'
        ),
        (
            'UNICODE_INTEGRITY_VIOLATION',
            'Unicode integrity',
            'Целостность Unicode',
            'Detects unsafe Unicode content.',
            'Выявляет небезопасные символы Unicode в содержимом.'
        ),
        (
            'PROVIDER_HARD_LIMIT_EXCEEDED',
            'Provider hard limit',
            'Превышение жёсткого лимита провайдера',
            'Detects content that exceeds a provider hard limit.',
            'Выявляет содержимое, превышающее жёсткий лимит провайдера.'
        ),
        (
            'PROVIDER_SAFE_ZONE_EXCEEDED',
            'Provider safe zone',
            'Выход за безопасную зону провайдера',
            'Warns when content leaves the provider safe zone.',
            'Предупреждает, когда содержимое выходит за безопасную зону провайдера.'
        ),
        (
            'RECIPIENT_ID_EXPOSED',
            'Recipient identifier exposure',
            'Раскрытие идентификатора получателя',
            'Detects a recipient identifier in push content.',
            'Выявляет идентификатор получателя в содержимом push-сообщения.'
        ),
        (
            'PII_CONFIRMED',
            'Confirmed PII',
            'Подтверждённые персональные данные',
            'Detects confirmed personally identifiable information.',
            'Выявляет подтверждённые персональные данные в содержимом.'
        ),
        (
            'PII_CANDIDATE',
            'Possible PII',
            'Возможные персональные данные',
            'Flags a possible personal-data disclosure for review.',
            'Помечает возможное раскрытие персональных данных для проверки.'
        ),
        (
            'SECRET_EXPOSED',
            'Secret exposure',
            'Раскрытие секретных данных',
            'Detects credentials and secret-like material.',
            'Выявляет учётные данные и другие потенциально секретные сведения.'
        ),
        (
            'EXACT_CONTENT_DUPLICATE',
            'Exact content duplicate',
            'Точный дубликат содержимого',
            'Detects duplicate normalized push content in a run.',
            'Выявляет дубликаты нормализованного содержимого push-сообщений в одном запуске.'
        ),
        (
            'DUPLICATE_RECIPIENT',
            'Duplicate recipient',
            'Повторная отправка получателю',
            'Detects duplicate recipient delivery in a run.',
            'Выявляет повторную доставку одному получателю в одном запуске.'
        ),
        (
            'BRAND_GUIDE_FORBIDDEN_PHRASE',
            'Brand-guide forbidden phrase',
            'Запрещённая фраза по бренд-гайду',
            'Checks a claim against an immutable reference snapshot.',
            'Сверяет утверждение с неизменяемым снимком источника истины.'
        ),
        (
            'TERMINOLOGY_DENYLIST_MATCH',
            'Terminology denylist match',
            'Запрещённый термин',
            'Checks a claim against an immutable reference snapshot.',
            'Сверяет утверждение с неизменяемым снимком источника истины.'
        ),
        (
            'PRODUCT_CATALOG_INACTIVE_REFERENCE',
            'Inactive product reference',
            'Неактивный товар в каталоге',
            'Checks a claim against an immutable reference snapshot.',
            'Сверяет утверждение с неизменяемым снимком источника истины.'
        ),
        (
            'PRODUCT_AVAILABILITY_MISMATCH',
            'Product availability mismatch',
            'Несоответствие доступности товара',
            'Checks a claim against an immutable reference snapshot.',
            'Сверяет утверждение с неизменяемым снимком источника истины.'
        ),
        (
            'PRODUCT_PRICE_MISMATCH',
            'Product price mismatch',
            'Несоответствие цены товара',
            'Checks a claim against an immutable reference snapshot.',
            'Сверяет утверждение с неизменяемым снимком источника истины.'
        ),
        (
            'PROMOTION_MINIMUM_ORDER_MISMATCH',
            'Promotion minimum-order mismatch',
            'Несоответствие минимальной суммы заказа по акции',
            'Checks a claim against an immutable reference snapshot.',
            'Сверяет утверждение с неизменяемым снимком источника истины.'
        ),
        (
            'PROMOTION_PRODUCT_MISMATCH',
            'Promotion product mismatch',
            'Несоответствие товара условиям акции',
            'Checks a claim against an immutable reference snapshot.',
            'Сверяет утверждение с неизменяемым снимком источника истины.'
        ),
        (
            'PROMOTION_NOT_EFFECTIVE',
            'Inactive promotion claim',
            'Упоминание неактивной акции',
            'Checks a claim against an immutable reference snapshot.',
            'Сверяет утверждение с неизменяемым снимком источника истины.'
        ),
        (
            'PROMOTION_DISCOUNT_MISMATCH',
            'Promotion discount mismatch',
            'Несоответствие скидки по акции',
            'Checks a claim against an immutable reference snapshot.',
            'Сверяет утверждение с неизменяемым снимком источника истины.'
        ),
        (
            'PROMOTION_QUALIFIER_MISSING',
            'Promotion qualifier missing',
            'Не указано обязательное условие акции',
            'Checks a claim against an immutable reference snapshot.',
            'Сверяет утверждение с неизменяемым снимком источника истины.'
        ),
        (
            'ELIGIBILITY_QUALIFIER_MISSING',
            'Eligibility qualifier missing',
            'Не указано условие участия',
            'Checks a claim against an immutable reference snapshot.',
            'Сверяет утверждение с неизменяемым снимком источника истины.'
        ),
        (
            'CAMPAIGN_OBJECTIVE_CTA_MISSING',
            'Campaign objective CTA missing',
            'Нет призыва к действию для цели кампании',
            'Checks a claim against an immutable reference snapshot.',
            'Сверяет утверждение с неизменяемым снимком источника истины.'
        ),
        (
            'CAMPAIGN_OBJECTIVE_CLAIM_NOT_ALLOWED',
            'Campaign objective claim not allowed',
            'Недопустимое утверждение для цели кампании',
            'Checks a claim against an immutable reference snapshot.',
            'Сверяет утверждение с неизменяемым снимком источника истины.'
        ),
        (
            'DELIVERY_SLA_MISMATCH',
            'Delivery SLA mismatch',
            'Несоответствие срока доставки',
            'Checks a claim against an immutable reference snapshot.',
            'Сверяет утверждение с неизменяемым снимком источника истины.'
        ),
        (
            'DELIVERY_FEE_MISMATCH',
            'Delivery fee mismatch',
            'Неверное утверждение о бесплатной доставке',
            'Checks a claim against an immutable reference snapshot.',
            'Сверяет утверждение с неизменяемым снимком источника истины.'
        ),
        (
            'DELIVERY_FEE_AMOUNT_MISMATCH',
            'Delivery fee amount mismatch',
            'Несоответствие стоимости доставки',
            'Checks a claim against an immutable reference snapshot.',
            'Сверяет утверждение с неизменяемым снимком источника истины.'
        ),
        (
            'DELIVERY_SLA_QUALIFIER_MISSING',
            'Delivery SLA qualifier missing',
            'Не указано обязательное условие доставки',
            'Checks a claim against an immutable reference snapshot.',
            'Сверяет утверждение с неизменяемым снимком источника истины.'
        ),
        (
            'TOV_KEYCAP_DIGIT',
            'Digit emoji',
            'Цифровой эмодзи',
            'Keycap и digit emoji отсутствуют.',
            'Эмодзи-клавиша и цифровой эмодзи отсутствуют.'
        )
)
UPDATE push_evaluator_definitions AS definition
   SET label = CASE
           WHEN definition.label = localized.legacy_label
               THEN localized.localized_label
           ELSE definition.label
       END,
       description = CASE
           WHEN definition.description = localized.legacy_description
               THEN localized.localized_description
           ELSE definition.description
       END,
       definition_revision = definition.definition_revision + 1,
       updated_by = 'flyway-v594',
       updated_at = GREATEST(definition.updated_at, CURRENT_TIMESTAMP)
  FROM localized_evaluator_copy AS localized
 WHERE definition.evaluator_code = localized.evaluator_code
   AND definition.ownership_kind = 'PACKAGED'
   AND (
       definition.label = localized.legacy_label
       OR definition.description = localized.legacy_description
   );
