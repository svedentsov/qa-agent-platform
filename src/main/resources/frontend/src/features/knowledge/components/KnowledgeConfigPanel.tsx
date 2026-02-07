import React, { FC, useState, useEffect, useMemo } from 'react';
import { X, Loader2, Save, Settings } from 'lucide-react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api, SystemSettingsMap } from '../../../api';
import styles from './KnowledgeConfigPanel.module.css';

interface KnowledgeConfigPanelProps {
    isOpen: boolean;
    onClose: () => void;
}

const ARRANGEMENT_OPTIONS = [
    { value: 'sandwich', label: 'Sandwich (Best at ends)' },
    { value: 'recency', label: 'Recency (Newest first)' },
    { value: 'passthrough', label: 'Passthrough (As is)' },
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
                return 'Должен быть меньше Chunk Size';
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
                            <div className={styles.section}>
                                <div className={styles.fieldGroup}>
                                    <label className={styles.label}>Embedding Model</label>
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
                                    <p className={styles.helperText}>Модель для создания векторных представлений</p>
                                </div>
                            </div>

                            <div className={styles.section}>
                                <h4 className={styles.sectionTitle}>Параметры поиска</h4>
                                <div className={styles.fieldGroup}>
                                    <label className={styles.label}>
                                        Top K <span className={styles.labelHint}>(1-20)</span>
                                    </label>
                                    <input
                                        type="text"
                                        inputMode="numeric"
                                        pattern="[0-9]*"
                                        className={`${styles.input} ${errors[SETTING_KEYS.TOP_K] ? styles.inputError : ''}`}
                                        value={getValue(SETTING_KEYS.TOP_K)}
                                        onChange={(e) => handleChange(SETTING_KEYS.TOP_K, e.target.value)}
                                        onBlur={(e) => handleBlur(SETTING_KEYS.TOP_K, e.target.value)}
                                    />
                                    {errors[SETTING_KEYS.TOP_K] ? (
                                        <p className={styles.errorText}>{errors[SETTING_KEYS.TOP_K]}</p>
                                    ) : (
                                        <p className={styles.helperText}>Количество извлекаемых документов</p>
                                    )}
                                </div>

                                <div className={styles.fieldGroup}>
                                    <label className={styles.label}>
                                        Similarity Threshold <span className={styles.labelHint}>(0-1)</span>
                                    </label>
                                    <input
                                        type="text"
                                        inputMode="decimal"
                                        className={`${styles.input} ${errors[SETTING_KEYS.SIMILARITY_THRESHOLD] ? styles.inputError : ''}`}
                                        value={getValue(SETTING_KEYS.SIMILARITY_THRESHOLD)}
                                        onChange={(e) => handleChange(SETTING_KEYS.SIMILARITY_THRESHOLD, e.target.value)}
                                        onBlur={(e) => handleBlur(SETTING_KEYS.SIMILARITY_THRESHOLD, e.target.value)}
                                    />
                                    {errors[SETTING_KEYS.SIMILARITY_THRESHOLD] ? (
                                        <p className={styles.errorText}>{errors[SETTING_KEYS.SIMILARITY_THRESHOLD]}</p>
                                    ) : (
                                        <p className={styles.helperText}>Порог отсечения (0.0 - 1.0)</p>
                                    )}
                                </div>

                                <div className={styles.fieldGroup}>
                                    <label className={styles.label}>Hybrid Search Weight (Alpha)</label>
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
                                    <p className={styles.helperText}>Баланс: 0 (Только ключевые слова) → 1 (Только вектора)</p>
                                </div>

                                <div className={styles.fieldGroup}>
                                    <label className={styles.label}>Reranking</label>
                                    <select
                                        className={styles.select}
                                        value={getValue(SETTING_KEYS.RERANKING_ENABLED)}
                                        onChange={(e) => handleChange(SETTING_KEYS.RERANKING_ENABLED, e.target.value)}
                                    >
                                        <option value="true">Включено</option>
                                        <option value="false">Отключено</option>
                                    </select>
                                    <p className={styles.helperText}>Включить второй этап ранжирования</p>
                                </div>
                            </div>

                            <div className={styles.section}>
                                <h4 className={styles.sectionTitle}>Параметры чанкирования</h4>
                                <div className={styles.row}>
                                    <div className={styles.fieldGroup}>
                                        <label className={styles.label}>
                                            Chunk Size <span className={styles.labelHint}>(100-2000)</span>
                                        </label>
                                        <input
                                            type="text"
                                            inputMode="numeric"
                                            pattern="[0-9]*"
                                            className={`${styles.input} ${errors[SETTING_KEYS.CHUNK_SIZE] ? styles.inputError : ''}`}
                                            value={getValue(SETTING_KEYS.CHUNK_SIZE)}
                                            onChange={(e) => handleChange(SETTING_KEYS.CHUNK_SIZE, e.target.value)}
                                            onBlur={(e) => handleBlur(SETTING_KEYS.CHUNK_SIZE, e.target.value)}
                                        />
                                        {errors[SETTING_KEYS.CHUNK_SIZE] ? (
                                            <p className={styles.errorText}>{errors[SETTING_KEYS.CHUNK_SIZE]}</p>
                                        ) : (
                                            <p className={styles.helperText}>Размер фрагмента</p>
                                        )}
                                    </div>
                                    <div className={styles.fieldGroup}>
                                        <label className={styles.label}>
                                            Overlap <span className={styles.labelHint}>(0-512)</span>
                                        </label>
                                        <input
                                            type="text"
                                            inputMode="numeric"
                                            pattern="[0-9]*"
                                            className={`${styles.input} ${errors[SETTING_KEYS.CHUNK_OVERLAP] ? styles.inputError : ''}`}
                                            value={getValue(SETTING_KEYS.CHUNK_OVERLAP)}
                                            onChange={(e) => handleChange(SETTING_KEYS.CHUNK_OVERLAP, e.target.value)}
                                            onBlur={(e) => handleBlur(SETTING_KEYS.CHUNK_OVERLAP, e.target.value)}
                                        />
                                        {errors[SETTING_KEYS.CHUNK_OVERLAP] ? (
                                            <p className={styles.errorText}>{errors[SETTING_KEYS.CHUNK_OVERLAP]}</p>
                                        ) : (
                                            <p className={styles.helperText}>Перекрытие фрагментов</p>
                                        )}
                                    </div>
                                </div>
                            </div>

                            <div className={styles.section}>
                                <h4 className={styles.sectionTitle}>Стратегия контекста</h4>
                                <div className={styles.fieldGroup}>
                                    <label className={styles.label}>Arrangement</label>
                                    <select
                                        className={styles.select}
                                        value={getValue(SETTING_KEYS.ARRANGEMENT)}
                                        onChange={(e) => handleChange(SETTING_KEYS.ARRANGEMENT, e.target.value)}
                                    >
                                        {ARRANGEMENT_OPTIONS.map(opt => (
                                            <option key={opt.value} value={opt.value}>{opt.label}</option>
                                        ))}
                                    </select>
                                    <p className={styles.helperText}>Порядок расположения найденных документов</p>
                                </div>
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
