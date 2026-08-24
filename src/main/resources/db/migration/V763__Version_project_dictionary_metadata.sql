-- Dictionary presentation is authored project data.  Keep the technical
-- dictionary_type stable for bindings, but version the human name and
-- description together with the encrypted entries.

ALTER TABLE push_project_dictionary_drafts
    ADD COLUMN display_name VARCHAR(160),
    ADD COLUMN description VARCHAR(1000);

ALTER TABLE push_project_dictionary_versions
    ADD COLUMN display_name VARCHAR(160),
    ADD COLUMN description VARCHAR(1000);

UPDATE push_project_dictionary_drafts
   SET display_name = CASE dictionary_type
           WHEN 'COUNTRY_POLICY' THEN 'Политика стран'
           WHEN 'HOLIDAY_POLICY' THEN 'Политика праздников'
           WHEN 'LEGAL_REFERENCE' THEN 'Юридические справки'
           WHEN 'EMOJI_COMPATIBILITY_POLICY' THEN 'Совместимые emoji'
           WHEN 'PRODUCT_CATALOG' THEN 'Каталог продуктов'
           WHEN 'EDITORIAL_LEXICON' THEN 'Редакционный словарь'
           WHEN 'PAIN_WORD_LIST' THEN 'Нежелательные слова'
           WHEN 'BRAND_DICTIONARY' THEN 'Бренды и написания'
           WHEN 'WORD_REPLACEMENTS' THEN 'Замены'
           WHEN 'EXCEPTIONS' THEN 'Исключения'
           WHEN 'EMOJI_ALLOWLIST' THEN 'Разрешённые emoji'
           ELSE dictionary_type
       END,
       description = CASE dictionary_type
           WHEN 'COUNTRY_POLICY' THEN 'Контекстные правила и ограничения для упоминаний стран.'
           WHEN 'HOLIDAY_POLICY' THEN 'Праздники, даты и допустимые формулировки.'
           WHEN 'LEGAL_REFERENCE' THEN 'Проверяемые юридические ограничения и разрешённые формулировки.'
           WHEN 'EMOJI_COMPATIBILITY_POLICY' THEN 'Emoji, совместимые с целевыми устройствами проекта.'
           WHEN 'PRODUCT_CATALOG' THEN 'Канонические названия и сведения о продуктах.'
           WHEN 'EDITORIAL_LEXICON' THEN 'Допустимые редакционные формулировки.'
           WHEN 'PAIN_WORD_LIST' THEN 'Слова, требующие предупреждения или замены.'
           WHEN 'BRAND_DICTIONARY' THEN 'Правильные варианты брендов и продуктов.'
           WHEN 'WORD_REPLACEMENTS' THEN 'Нежелательные варианты и рекомендуемые замены.'
           WHEN 'EXCEPTIONS' THEN 'Разрешённые исключения из правил.'
           WHEN 'EMOJI_ALLOWLIST' THEN 'Проектный список разрешённых emoji.'
           ELSE 'Проектный справочник.'
       END;

-- Published rows are append-only.  Temporarily disable only their exact
-- UPDATE guard for this one migration-owned backfill; the transaction and
-- table lock guarantee that no runtime mutation can interleave.
LOCK TABLE push_project_dictionary_versions IN ACCESS EXCLUSIVE MODE;
ALTER TABLE push_project_dictionary_versions
    DISABLE TRIGGER trg_guard_push_project_dictionary_version_update;

UPDATE push_project_dictionary_versions
   SET display_name = CASE dictionary_type
           WHEN 'COUNTRY_POLICY' THEN 'Политика стран'
           WHEN 'HOLIDAY_POLICY' THEN 'Политика праздников'
           WHEN 'LEGAL_REFERENCE' THEN 'Юридические справки'
           WHEN 'EMOJI_COMPATIBILITY_POLICY' THEN 'Совместимые emoji'
           WHEN 'PRODUCT_CATALOG' THEN 'Каталог продуктов'
           WHEN 'EDITORIAL_LEXICON' THEN 'Редакционный словарь'
           WHEN 'PAIN_WORD_LIST' THEN 'Нежелательные слова'
           WHEN 'BRAND_DICTIONARY' THEN 'Бренды и написания'
           WHEN 'WORD_REPLACEMENTS' THEN 'Замены'
           WHEN 'EXCEPTIONS' THEN 'Исключения'
           WHEN 'EMOJI_ALLOWLIST' THEN 'Разрешённые emoji'
           ELSE dictionary_type
       END,
       description = CASE dictionary_type
           WHEN 'COUNTRY_POLICY' THEN 'Контекстные правила и ограничения для упоминаний стран.'
           WHEN 'HOLIDAY_POLICY' THEN 'Праздники, даты и допустимые формулировки.'
           WHEN 'LEGAL_REFERENCE' THEN 'Проверяемые юридические ограничения и разрешённые формулировки.'
           WHEN 'EMOJI_COMPATIBILITY_POLICY' THEN 'Emoji, совместимые с целевыми устройствами проекта.'
           WHEN 'PRODUCT_CATALOG' THEN 'Канонические названия и сведения о продуктах.'
           WHEN 'EDITORIAL_LEXICON' THEN 'Допустимые редакционные формулировки.'
           WHEN 'PAIN_WORD_LIST' THEN 'Слова, требующие предупреждения или замены.'
           WHEN 'BRAND_DICTIONARY' THEN 'Правильные варианты брендов и продуктов.'
           WHEN 'WORD_REPLACEMENTS' THEN 'Нежелательные варианты и рекомендуемые замены.'
           WHEN 'EXCEPTIONS' THEN 'Разрешённые исключения из правил.'
           WHEN 'EMOJI_ALLOWLIST' THEN 'Проектный список разрешённых emoji.'
           ELSE 'Проектный справочник.'
       END;

ALTER TABLE push_project_dictionary_versions
    ENABLE TRIGGER trg_guard_push_project_dictionary_version_update;

ALTER TABLE push_project_dictionary_drafts
    ALTER COLUMN display_name SET NOT NULL,
    ALTER COLUMN description SET NOT NULL,
    ADD CONSTRAINT chk_push_project_dictionary_draft_metadata
        CHECK (
            display_name = btrim(display_name)
            AND char_length(display_name) BETWEEN 1 AND 160
            AND description = btrim(description)
            AND char_length(description) BETWEEN 1 AND 1000
        );

ALTER TABLE push_project_dictionary_versions
    ALTER COLUMN display_name SET NOT NULL,
    ALTER COLUMN description SET NOT NULL,
    ADD CONSTRAINT chk_push_project_dictionary_version_metadata
        CHECK (
            display_name = btrim(display_name)
            AND char_length(display_name) BETWEEN 1 AND 160
            AND description = btrim(description)
            AND char_length(description) BETWEEN 1 AND 1000
        );

COMMENT ON COLUMN push_project_dictionary_drafts.display_name IS
    'User-authored dictionary name versioned with the draft.';
COMMENT ON COLUMN push_project_dictionary_drafts.description IS
    'User-authored dictionary description versioned with the draft.';
COMMENT ON COLUMN push_project_dictionary_versions.display_name IS
    'Immutable published dictionary name rendered into evaluator prompts.';
COMMENT ON COLUMN push_project_dictionary_versions.description IS
    'Immutable published dictionary description rendered into evaluator prompts.';
