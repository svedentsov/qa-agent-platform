export const ARRANGEMENT_OPTIONS = [
    { value: 'sandwich', label: 'Сэндвич (лучшие с обеих сторон)' },
    { value: 'recency', label: 'По новизне (новые сначала)' },
    { value: 'passthrough', label: 'Без изменения порядка (как есть)' },
];

export const SETTING_KEYS = {
    EMBEDDING_MODEL: 'spring.ai.ollama.embedding.options.model',
    TOP_K: 'app.rag.retrieval.hybrid.vector-search.top-k',
    SIMILARITY_THRESHOLD: 'app.rag.retrieval.hybrid.vector-search.similarity-threshold',
    ALPHA: 'app.rag.retrieval.hybrid.alpha',
    RERANKING_ENABLED: 'app.reranking.enabled',
    CHUNK_SIZE: 'app.ingestion.chunking.default-chunk-size',
    CHUNK_OVERLAP: 'app.ingestion.chunking.chunk-overlap',
    ARRANGEMENT: 'app.rag.arrangement-strategy',
} as const;

export const RUSSIAN_LABELS: Record<string, string> = {
    [SETTING_KEYS.EMBEDDING_MODEL]: 'Модель эмбеддингов',
    [SETTING_KEYS.TOP_K]: 'Количество результатов',
    [SETTING_KEYS.SIMILARITY_THRESHOLD]: 'Порог схожести',
    [SETTING_KEYS.ALPHA]: 'Вес гибридного поиска',
    [SETTING_KEYS.RERANKING_ENABLED]: 'Переранжирование',
    [SETTING_KEYS.CHUNK_SIZE]: 'Размер фрагмента',
    [SETTING_KEYS.CHUNK_OVERLAP]: 'Перекрытие',
    [SETTING_KEYS.ARRANGEMENT]: 'Расположение',
};

export const TOOLTIP_INFO: Record<string, { name: string; description: string }> = {
    [SETTING_KEYS.EMBEDDING_MODEL]: {
        name: 'Модель эмбеддингов',
        description: 'Модель нейронной сети, которая преобразует текст в векторные представления (эмбеддинги). Эти векторы используются для семантического поиска похожих документов. Рекомендуется использовать модель, совместимую с выбранной языковой моделью.'
    },
    [SETTING_KEYS.TOP_K]: {
        name: 'Количество результатов',
        description: 'Максимальное количество документов, которые будут извлечены из базы знаний для ответа на запрос. Большее значение дает больше контекста, но увеличивает время обработки и может ввести лишнюю информацию. Оптимально: 3-7 документов.'
    },
    [SETTING_KEYS.SIMILARITY_THRESHOLD]: {
        name: 'Порог схожести',
        description: 'Минимальное значение косинусной схожести (от 0.0 до 1.0), при котором документ считается релевантным. Документы с меньшей схожестью отбрасываются. Высокое значение (0.8+) дает точные, но меньше результатов. Низкое значение (0.5+) дает больше результатов, но с меньшей релевантностью.'
    },
    [SETTING_KEYS.ALPHA]: {
        name: 'Вес гибридного поиска (альфа)',
        description: 'Коэффициент балансировки между полнотекстовым поиском (FTS) и векторным поиском. Значение 0.0 — только полнотекстовый поиск (точное совпадение слов). Значение 1.0 — только семантический векторный поиск (по смыслу). Значение 0.5 — равный вес обоих методов. Рекомендуется 0.7 для большинства случаев.'
    },
    [SETTING_KEYS.RERANKING_ENABLED]: {
        name: 'Переранжирование',
        description: 'Двухэтапная система поиска: сначала извлекается больший набор кандидатов (Top K), затем модель переранжирования переоценивает их релевантность и оставляет только лучшие. Значительно улучшает качество результатов при небольшом увеличении времени ответа.'
    },
    [SETTING_KEYS.CHUNK_SIZE]: {
        name: 'Размер фрагмента',
        description: 'Размер каждого фрагмента текста при разбиении документов (в символах). Меньшие фрагменты (256-512) дают более точное соответствие запросу, но теряют широкий контекст. Большие фрагменты (1024+) сохраняют больше контекста, но могут содержать нерелевантную информацию. Рекомендуется 512-1024.'
    },
    [SETTING_KEYS.CHUNK_OVERLAP]: {
        name: 'Перекрытие фрагментов',
        description: 'Количество символов перекрытия между соседними фрагментами. Перекрытие помогает сохранить контекст на границах фрагментов и не потерять важную информацию. Рекомендуется 10-20% от размера фрагмента. Не должен превышать размер фрагмента.'
    },
    [SETTING_KEYS.ARRANGEMENT]: {
        name: 'Стратегия расположения',
        description: 'Стратегия упорядочивания извлеченных документов перед отправкой в языковую модель:\n• Сэндвич — наиболее релевантные документы помещаются в начало и конец контекста (лучшее качество)\n• По новизне — документы сортируются по времени создания (новые сначала)\n• Без изменения порядка — сохраняется порядок, полученный от поисковой системы'
    },
};

export const DEFAULT_VALUES: Record<string, string> = {
    [SETTING_KEYS.EMBEDDING_MODEL]: 'nomic-embed-text',
    [SETTING_KEYS.TOP_K]: '5',
    [SETTING_KEYS.SIMILARITY_THRESHOLD]: '0.7',
    [SETTING_KEYS.ALPHA]: '0.7',
    [SETTING_KEYS.RERANKING_ENABLED]: 'true',
    [SETTING_KEYS.CHUNK_SIZE]: '512',
    [SETTING_KEYS.CHUNK_OVERLAP]: '64',
    [SETTING_KEYS.ARRANGEMENT]: 'sandwich',
};

export const VALIDATION_LIMITS = {
    [SETTING_KEYS.TOP_K]: { min: 1, max: 20 },
    [SETTING_KEYS.SIMILARITY_THRESHOLD]: { min: 0, max: 1 },
    [SETTING_KEYS.CHUNK_SIZE]: { min: 100, max: 2000 },
    [SETTING_KEYS.CHUNK_OVERLAP]: { min: 0, max: 512 },
} as const;
