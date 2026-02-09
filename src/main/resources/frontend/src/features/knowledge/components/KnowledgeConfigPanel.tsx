import React, { FC, useState, useEffect, useMemo } from 'react';
import { X, Loader2, Save, Settings } from 'lucide-react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api, SystemSettingsMap } from '../../../api';
import { Tooltip } from '../../../components/Tooltip';
import styles from './KnowledgeConfigPanel.module.css';

interface KnowledgeConfigPanelProps {
    isOpen: boolean;
    onClose: () => void;
}

const ARRANGEMENT_OPTIONS = [
    { value: 'sandwich', label: 'Sandwich (лучшие с обеих сторон)' },
    { value: 'recency', label: 'Recency (новые сначала)' },
    { value: 'passthrough', label: 'Passthrough (как есть)' },
];

const SETTING_KEYS = {
    EMBEDDING_MODEL: 'spring.ai.ollama.embedding.options.model',
    TOP_K: 'app.rag.retrieval.hybrid.vector-search.top-k',
    SIMILARITY_THRESHOLD: 'app.rag.retrieval.hybrid.vector-search.similarity-threshold',
    ALPHA: 'app.rag.retrieval.hybrid.alpha',
    RERANKING_ENABLED: 'app.reranking.enabled',
    CHUNK_SIZE: 'app.ingestion.chunking.default-chunk-size',
    CHUNK_OVERLAP: 'app.ingestion.chunking.chunk-overlap',
    ARRANGEMENT: 'app.rag.arrangement-strategy',
} as const;

const RUSSIAN_LABELS: Record<string, string> = {
    [SETTING_KEYS.EMBEDDING_MODEL]: 'Модель эмбеддингов',
    [SETTING_KEYS.TOP_K]: 'Top K',
    [SETTING_KEYS.SIMILARITY_THRESHOLD]: 'Порог схожести',
    [SETTING_KEYS.ALPHA]: 'Вес гибридного поиска',
    [SETTING_KEYS.RERANKING_ENABLED]: 'Переранжирование',
    [SETTING_KEYS.CHUNK_SIZE]: 'Размер фрагмента',
    [SETTING_KEYS.CHUNK_OVERLAP]: 'Перекрытие',
    [SETTING_KEYS.ARRANGEMENT]: 'Расположение',
};

const TOOLTIP_INFO: Record<string, { name: string; description: string }> = {
    [SETTING_KEYS.EMBEDDING_MODEL]: {
        name: 'Embedding Model',
        description: 'Модель нейронной сети, которая преобразует текст в векторные представления (эмбеддинги). Эти векторы используются для семантического поиска похожих документов. Рекомендуется использовать модель, совместимую с выбранной LLM.'
    },
    [SETTING_KEYS.TOP_K]: {
        name: 'Top K',
        description: 'Максимальное количество документов, которые будут извлечены из базы знаний для ответа на запрос. Большее значение дает больше контекста, но увеличивает время обработки и может ввести лишнюю информацию. Оптимально: 3-7 документов.'
    },
    [SETTING_KEYS.SIMILARITY_THRESHOLD]: {
        name: 'Similarity Threshold',
        description: 'Минимальное значение косинусной схожести (от 0.0 до 1.0), при котором документ считается релевантным. Документы с меньшей схожестью отбрасываются. Высокое значение (0.8+) дает точные, но меньше результатов. Низкое значение (0.5+) дает больше результатов, но с меньшей релевантностью.'
    },
    [SETTING_KEYS.ALPHA]: {
        name: 'Hybrid Search Weight (Alpha)',
        description: 'Коэффициент балансировки между полнотекстовым поиском (FTS) и векторным поиском. Значение 0.0 — только полнотекстовый поиск (точное совпадение слов). Значение 1.0 — только семантический векторный поиск (по смыслу). Значение 0.5 — равный вес обоих методов. Рекомендуется 0.7 для большинства случаев.'
    },
    [SETTING_KEYS.RERANKING_ENABLED]: {
        name: 'Reranking',
        description: 'Двухэтапная система поиска: сначала извлекается больший набор кандидатов (Top K), затем модель переранжирования переоценивает их релевантность и оставляет только лучшие. Значительно улучшает качество результатов при небольшом увеличении времени ответа.'
    },
    [SETTING_KEYS.CHUNK_SIZE]: {
        name: 'Chunk Size',
        description: 'Размер каждого фрагмента текста при разбиении документов (в символах). Меньшие фрагменты (256-512) дают более точное соответствие запросу, но теряют широкий контекст. Большие фрагменты (1024+) сохраняют больше контекста, но могут содержать нерелевантную информацию. Рекомендуется 512-1024.'
    },
    [SETTING_KEYS.CHUNK_OVERLAP]: {
        name: 'Chunk Overlap',
        description: 'Количество символов перекрытия между соседними фрагментами. Перекрытие помогает сохранить контекст на границах фрагментов и не потерять важную информацию. Рекомендуется 10-20% от размера фрагмента. Не должен превышать размер фрагмента.'
    },
    [SETTING_KEYS.ARRANGEMENT]: {
        name: 'Arrangement Strategy',
        description: 'Стратегия упорядочивания извлеченных документов перед отправкой в LLM:\n• Sandwich — наиболее релевантные документы помещаются в начало и конец контекста (лучшее качество)\n• Recency — документы сортируются по времени создания (новые сначала)\n• Passthrough — сохраняется порядок, полученный от поисковой системы'
    },
};

const DEFAULT_VALUES: Record<string, string> = {
    [SETTING_KEYS.EMBEDDING_MODEL]: 'nomic-embed-text',
    [SETTING_KEYS.TOP_K]: '5',
    [SETTING_KEYS.SIMILARITY_THRESHOLD]: '0.7',
    [SETTING_KEYS.ALPHA]: '0.7',
    [SETTING_KEYS.RERANKING_ENABLED]: 'true',
    [SETTING_KEYS.CHUNK_SIZE]: '512',
    [SETTING_KEYS.CHUNK_OVERLAP]: '64',
    [SETTING_KEYS.ARRANGEMENT]: 'sandwich',
};

const VALIDATION_LIMITS = {
    [SETTING_KEYS.TOP_K]: { min: 1, max: 20 },
    [SETTING_KEYS.SIMILARITY_THRESHOLD]: { min: 0, max: 1 },
    [SETTING_KEYS.CHUNK_SIZE]: { min: 100, max: 2000 },
    [SETTING_KEYS.CHUNK_OVERLAP]: { min: 0, max: 512 },
} as const;

const validateNumber = (key: string, value: string): string | null => {
    const limits = VALIDATION_LIMITS[key as keyof typeof VALIDATION_LIMITS];
    if (!limits) return null;
    const num = parseFloat(value);
    if (isNaN(num)) return 'Введите число';
    if (num < limits.min) return `Минимум ${limits.min}`;
    if (num > limits.max) return `Максимум ${limits.max}`;
    return null;
};

export const KnowledgeConfigPanel: FC<KnowledgeConfigPanelProps> = ({
    isOpen,
    onClose
}) => {
    const queryClient = useQueryClient();
    const [draftSettings, setDraftSettings] = useState<SystemSettingsMap>({});
    const [hasChanges, setHasChanges] = useState(false);
    const [errors, setErrors] = useState<Record<string, string>>({});
    const [animationReady, setAnimationReady] = useState(false);

    const { data: serverSettings, isLoading } = useQuery({
        queryKey: ['systemSettings'],
        queryFn: api.getSystemSettings,
        enabled: isOpen,
        staleTime: 0,
    });

    const { data: models = [], isLoading: isModelsLoading } = useQuery({
        queryKey: ['models'],
        queryFn: api.getModels,
        enabled: isOpen,
        staleTime: 1000 * 60 * 5,
    });

    useEffect(() => {
        if (isOpen && serverSettings) {
            const relevant: SystemSettingsMap = {};
            Object.values(SETTING_KEYS).forEach(key => {
                relevant[key] = serverSettings[key] ?? DEFAULT_VALUES[key];
            });
            setDraftSettings(relevant);
            setHasChanges(false);
            setErrors({});
        }
    }, [isOpen, serverSettings]);

    useEffect(() => {
        const handleKeyDown = (e: KeyboardEvent) => {
            if (e.key === 'Escape' && isOpen) {
                onClose();
            }
        };
        if (isOpen) {
            document.addEventListener('keydown', handleKeyDown);
            // Отключаем tooltip на время анимации (400ms)
            setAnimationReady(false);
            const timer = setTimeout(() => setAnimationReady(true), 450);
            return () => {
                document.removeEventListener('keydown', handleKeyDown);
                clearTimeout(timer);
            };
        }
    }, [isOpen, onClose]);

    const saveMutation = useMutation({
        mutationFn: async (changes: SystemSettingsMap) => {
            const promises = Object.entries(changes).map(([key, value]) =>
                api.updateSystemSetting(key, value)
            );
            await Promise.all(promises);
        },
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: ['systemSettings'] });
            setHasChanges(false);
        },
        onError: (e: Error) => {
            toast.error(`Ошибка сохранения: ${e.message}`);
        }
    });

    const validateField = (key: string, value: string): string | null => {
        const numError = validateNumber(key, value);
        if (numError) return numError;
        if (key === SETTING_KEYS.CHUNK_OVERLAP) {
            const chunkSize = parseInt(draftSettings[SETTING_KEYS.CHUNK_SIZE] || DEFAULT_VALUES[SETTING_KEYS.CHUNK_SIZE]);
            const overlap = parseInt(value);
            if (overlap >= chunkSize) {
                return 'Должен быть меньше размера фрагмента';
            }
        }
        return null;
    };

    const handleChange = (key: string, value: string) => {
        setDraftSettings(prev => {
            const newState = { ...prev, [key]: value };
            const changed = Object.keys(newState).some(
                k => newState[k] !== (serverSettings?.[k] ?? DEFAULT_VALUES[k])
            );
            setHasChanges(changed);
            const error = validateField(key, value);
            setErrors(err => ({ ...err, [key]: error || '' }));
            if (key === SETTING_KEYS.CHUNK_SIZE) {
                const overlapValue = newState[SETTING_KEYS.CHUNK_OVERLAP] || DEFAULT_VALUES[SETTING_KEYS.CHUNK_OVERLAP];
                const overlapError = validateField(SETTING_KEYS.CHUNK_OVERLAP, overlapValue);
                setErrors(err => ({ ...err, [SETTING_KEYS.CHUNK_OVERLAP]: overlapError || '' }));
            }
            return newState;
        });
    };

    const hasErrors = useMemo(() => {
        return Object.values(errors).some(e => e && e.length > 0);
    }, [errors]);

    const handleSave = () => {
        if (!serverSettings || hasErrors) return;
        const changes: SystemSettingsMap = {};
        Object.keys(draftSettings).forEach(key => {
            const originalValue = serverSettings[key] ?? DEFAULT_VALUES[key];
            if (draftSettings[key] !== originalValue) {
                changes[key] = draftSettings[key];
            }
        });
        if (Object.keys(changes).length > 0) {
            saveMutation.mutate(changes);
        }
    };

    const handleReset = () => {
        setDraftSettings({ ...DEFAULT_VALUES });
        setHasChanges(false);
        setErrors({});
    };

    const getValue = (key: string) => draftSettings[key] ?? DEFAULT_VALUES[key] ?? '';
    const alphaValue = parseFloat(getValue(SETTING_KEYS.ALPHA) || '0.7');
    const isSaving = saveMutation.isPending;

    const handleBlur = (key: string, value: string) => {
        const error = validateField(key, value);
        setErrors(err => ({ ...err, [key]: error || '' }));
    };

    const renderLabel = (key: string) => {
        const info = TOOLTIP_INFO[key];
        const russianLabel = RUSSIAN_LABELS[key] || key;
        
        if (!info) {
            return <label className={styles.label}>{russianLabel}</label>;
        }

        return (
            <label className={styles.label}>
                <Tooltip content={
                    <div style={{ maxWidth: '280px' }}>
                        <div style={{ fontWeight: 600, marginBottom: '4px' }}>{info.name}</div>
                        <div style={{ fontSize: '0.9em', opacity: 0.9 }}>{info.description}</div>
                    </div>
                } position="top" disabled={!animationReady}>
                    <span className={`${styles.labelWithTooltip} ${!animationReady ? styles.labelTooltipDisabled : ''}`}>{russianLabel}</span>
                </Tooltip>
            </label>
        );
    };

    return (
        <>
            <div className={`${styles.overlay} ${isOpen ? styles.visible : ''}`} onClick={onClose} />
            <div className={`${styles.panel} ${isOpen ? styles.open : ''}`}>
                <div className={styles.header}>
                    <div className={styles.headerLeft}>
                        <div className={styles.iconBox}>
                            <Settings size={20} strokeWidth={1.5} />
                        </div>
                        <div className={styles.titleRow}>
                            <h3 className={styles.title}>Конфигурация</h3>
                            <span className={styles.category}>База знаний</span>
                        </div>
                    </div>
                    <button className={styles.closeButton} onClick={onClose}>
                        <X size={20} />
                    </button>
                </div>

                <div className={`${styles.body} customScrollbar`}>
                    {isLoading ? (
                        <div className={styles.loadingState}>
                            <Loader2 className="animate-spin" size={32} />
                        </div>
                    ) : (
                        <div className={styles.formContent}>
                            <div className={styles.fieldGroup}>
                                {renderLabel(SETTING_KEYS.EMBEDDING_MODEL)}
                                <select
                                    className={styles.select}
                                    value={getValue(SETTING_KEYS.EMBEDDING_MODEL)}
                                    onChange={(e) => handleChange(SETTING_KEYS.EMBEDDING_MODEL, e.target.value)}
                                    disabled={isModelsLoading || models.length === 0}
                                >
                                    {models.length === 0 ? (
                                        <option value="">Нет доступных моделей</option>
                                    ) : (
                                        models.map(m => (
                                            <option key={m.name} value={m.name}>{m.name}</option>
                                        ))
                                    )}
                                </select>
                            </div>

                            <div className={styles.fieldGroup}>
                                {renderLabel(SETTING_KEYS.TOP_K)}
                                <div className={styles.sliderRow}>
                                    <span className={styles.sliderLabel}>1</span>
                                    <input
                                        type="range"
                                        min="1"
                                        max="20"
                                        step="1"
                                        value={parseInt(getValue(SETTING_KEYS.TOP_K) || '5')}
                                        onChange={(e) => handleChange(SETTING_KEYS.TOP_K, e.target.value)}
                                        className={styles.slider}
                                    />
                                    <span className={styles.sliderLabel}>20</span>
                                    <span className={styles.sliderValue}>{getValue(SETTING_KEYS.TOP_K)}</span>
                                </div>
                            </div>

                            <div className={styles.fieldGroup}>
                                {renderLabel(SETTING_KEYS.SIMILARITY_THRESHOLD)}
                                <div className={styles.sliderRow}>
                                    <span className={styles.sliderLabel}>0</span>
                                    <input
                                        type="range"
                                        min="0"
                                        max="1"
                                        step="0.1"
                                        value={parseFloat(getValue(SETTING_KEYS.SIMILARITY_THRESHOLD) || '0.7')}
                                        onChange={(e) => handleChange(SETTING_KEYS.SIMILARITY_THRESHOLD, e.target.value)}
                                        className={styles.slider}
                                    />
                                    <span className={styles.sliderLabel}>1</span>
                                    <span className={styles.sliderValue}>{parseFloat(getValue(SETTING_KEYS.SIMILARITY_THRESHOLD)).toFixed(1)}</span>
                                </div>
                            </div>

                            <div className={styles.fieldGroup}>
                                {renderLabel(SETTING_KEYS.ALPHA)}
                                <div className={styles.sliderRow}>
                                    <span className={styles.sliderLabel}>FTS</span>
                                    <input
                                        type="range"
                                        min="0"
                                        max="1"
                                        step="0.1"
                                        value={alphaValue}
                                        onChange={(e) => handleChange(SETTING_KEYS.ALPHA, e.target.value)}
                                        className={styles.slider}
                                    />
                                    <span className={styles.sliderLabel}>Vec</span>
                                    <span className={styles.sliderValue}>{alphaValue.toFixed(1)}</span>
                                </div>
                            </div>

                            <div className={styles.fieldGroup}>
                                {renderLabel(SETTING_KEYS.RERANKING_ENABLED)}
                                <select
                                    className={styles.select}
                                    value={getValue(SETTING_KEYS.RERANKING_ENABLED)}
                                    onChange={(e) => handleChange(SETTING_KEYS.RERANKING_ENABLED, e.target.value)}
                                >
                                    <option value="true">Включено</option>
                                    <option value="false">Отключено</option>
                                </select>
                            </div>

                            <div className={styles.row}>
                                <div className={styles.fieldGroup}>
                                    <Tooltip content={
                                        <div style={{ maxWidth: '280px' }}>
                                            <div style={{ fontWeight: 600, marginBottom: '4px' }}>{TOOLTIP_INFO[SETTING_KEYS.CHUNK_SIZE]?.name}</div>
                                            <div style={{ fontSize: '0.9em', opacity: 0.9 }}>{TOOLTIP_INFO[SETTING_KEYS.CHUNK_SIZE]?.description}</div>
                                        </div>
                                    } position="top" disabled={!animationReady}>
                                        <label className={`${styles.label} ${styles.labelWithTooltip} ${!animationReady ? styles.labelTooltipDisabled : ''}`}>
                                            {RUSSIAN_LABELS[SETTING_KEYS.CHUNK_SIZE]} <span className={styles.labelHint}>(100-2000)</span>
                                        </label>
                                    </Tooltip>
                                    <input
                                        type="text"
                                        inputMode="numeric"
                                        pattern="[0-9]*"
                                        className={`${styles.input} ${errors[SETTING_KEYS.CHUNK_SIZE] ? styles.inputError : ''}`}
                                        value={getValue(SETTING_KEYS.CHUNK_SIZE)}
                                        onChange={(e) => handleChange(SETTING_KEYS.CHUNK_SIZE, e.target.value)}
                                        onBlur={(e) => handleBlur(SETTING_KEYS.CHUNK_SIZE, e.target.value)}
                                    />
                                    {errors[SETTING_KEYS.CHUNK_SIZE] && (
                                        <p className={styles.errorText}>{errors[SETTING_KEYS.CHUNK_SIZE]}</p>
                                    )}
                                </div>
                                <div className={styles.fieldGroup}>
                                    <Tooltip content={
                                        <div style={{ maxWidth: '280px' }}>
                                            <div style={{ fontWeight: 600, marginBottom: '4px' }}>{TOOLTIP_INFO[SETTING_KEYS.CHUNK_OVERLAP]?.name}</div>
                                            <div style={{ fontSize: '0.9em', opacity: 0.9 }}>{TOOLTIP_INFO[SETTING_KEYS.CHUNK_OVERLAP]?.description}</div>
                                        </div>
                                    } position="top" disabled={!animationReady}>
                                        <label className={`${styles.label} ${styles.labelWithTooltip} ${!animationReady ? styles.labelTooltipDisabled : ''}`}>
                                            {RUSSIAN_LABELS[SETTING_KEYS.CHUNK_OVERLAP]} <span className={styles.labelHint}>(0-512)</span>
                                        </label>
                                    </Tooltip>
                                    <input
                                        type="text"
                                        inputMode="numeric"
                                        pattern="[0-9]*"
                                        className={`${styles.input} ${errors[SETTING_KEYS.CHUNK_OVERLAP] ? styles.inputError : ''}`}
                                        value={getValue(SETTING_KEYS.CHUNK_OVERLAP)}
                                        onChange={(e) => handleChange(SETTING_KEYS.CHUNK_OVERLAP, e.target.value)}
                                        onBlur={(e) => handleBlur(SETTING_KEYS.CHUNK_OVERLAP, e.target.value)}
                                    />
                                    {errors[SETTING_KEYS.CHUNK_OVERLAP] && (
                                        <p className={styles.errorText}>{errors[SETTING_KEYS.CHUNK_OVERLAP]}</p>
                                    )}
                                </div>
                            </div>

                            <div className={styles.fieldGroup}>
                                {renderLabel(SETTING_KEYS.ARRANGEMENT)}
                                <select
                                    className={styles.select}
                                    value={getValue(SETTING_KEYS.ARRANGEMENT)}
                                    onChange={(e) => handleChange(SETTING_KEYS.ARRANGEMENT, e.target.value)}
                                >
                                    {ARRANGEMENT_OPTIONS.map(opt => (
                                        <option key={opt.value} value={opt.value}>{opt.label}</option>
                                    ))}
                                </select>
                            </div>
                        </div>
                    )}
                </div>

                <div className={styles.footer}>
                    <button
                        className={styles.resetButton}
                        onClick={handleReset}
                        disabled={isSaving || isLoading}
                        type="button"
                    >
                        Сбросить
                    </button>
                    <button
                        className={styles.submitButton}
                        onClick={handleSave}
                        disabled={isSaving || isLoading || !hasChanges || hasErrors}
                    >
                        {isSaving ? <Loader2 className="animate-spin" size={18} /> : <Save size={18} />}
                        Сохранить
                    </button>
                </div>
            </div>
        </>
    );
};
