import React, { FC, useState, useEffect, useMemo } from 'react';
import { X, Loader2, Save, Settings } from 'lucide-react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api, SystemSettingsMap } from '../../../api';
import { ConfigLabel, SliderField, NumberInputField } from './config';
import {
    SETTING_KEYS,
    ARRANGEMENT_OPTIONS,
    DEFAULT_VALUES,
} from '../config/config.constants';
import { validateField } from '../config/config.validation';
import styles from './KnowledgeConfigPanel.module.css';

interface KnowledgeConfigPanelProps {
    isOpen: boolean;
    onClose: () => void;
}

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

    // Initialize draft settings when panel opens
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

    // Handle escape key and animation
    useEffect(() => {
        const handleKeyDown = (e: KeyboardEvent) => {
            if (e.key === 'Escape' && isOpen) {
                onClose();
            }
        };
        if (isOpen) {
            document.addEventListener('keydown', handleKeyDown);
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
            toast.success('Настройки сохранены');
        },
        onError: (e: Error) => {
            toast.error(`Ошибка сохранения: ${e.message}`);
        }
    });

    const handleChange = (key: string, value: string) => {
        setDraftSettings(prev => {
            const newState = { ...prev, [key]: value };
            const changed = Object.keys(newState).some(
                k => newState[k] !== (serverSettings?.[k] ?? DEFAULT_VALUES[k])
            );
            setHasChanges(changed);

            // Validate current field
            const context = key === SETTING_KEYS.CHUNK_OVERLAP
                ? { chunkSize: newState[SETTING_KEYS.CHUNK_SIZE] || DEFAULT_VALUES[SETTING_KEYS.CHUNK_SIZE], chunkOverlap: value }
                : undefined;
            const error = validateField(key, value, context);
            setErrors(err => ({ ...err, [key]: error || '' }));

            // Re-validate chunk overlap when chunk size changes
            if (key === SETTING_KEYS.CHUNK_SIZE) {
                const overlapValue = newState[SETTING_KEYS.CHUNK_OVERLAP] || DEFAULT_VALUES[SETTING_KEYS.CHUNK_OVERLAP];
                const overlapError = validateField(SETTING_KEYS.CHUNK_OVERLAP, overlapValue, {
                    chunkSize: value,
                    chunkOverlap: overlapValue
                });
                setErrors(err => ({ ...err, [SETTING_KEYS.CHUNK_OVERLAP]: overlapError || '' }));
            }

            return newState;
        });
    };

    const handleBlur = (key: string, value: string) => {
        const context = key === SETTING_KEYS.CHUNK_OVERLAP
            ? { chunkSize: draftSettings[SETTING_KEYS.CHUNK_SIZE] || DEFAULT_VALUES[SETTING_KEYS.CHUNK_SIZE], chunkOverlap: value }
            : undefined;
        const error = validateField(key, value, context);
        setErrors(err => ({ ...err, [key]: error || '' }));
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
    const isSaving = saveMutation.isPending;

    if (!isOpen) {
        return null;
    }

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
                            {/* Модель эмбеддингов */}
                            <div className={styles.fieldGroup}>
                                <ConfigLabel settingKey={SETTING_KEYS.EMBEDDING_MODEL} animationReady={animationReady} />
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

                            {/* Top K */}
                            <SliderField
                                settingKey={SETTING_KEYS.TOP_K}
                                value={parseInt(getValue(SETTING_KEYS.TOP_K) || '5')}
                                min={1}
                                max={20}
                                step={1}
                                leftLabel="1"
                                rightLabel="20"
                                animationReady={animationReady}
                                onChange={(value) => handleChange(SETTING_KEYS.TOP_K, value)}
                            />

                            {/* Порог схожести */}
                            <SliderField
                                settingKey={SETTING_KEYS.SIMILARITY_THRESHOLD}
                                value={parseFloat(getValue(SETTING_KEYS.SIMILARITY_THRESHOLD) || '0.7')}
                                min={0}
                                max={1}
                                step={0.1}
                                leftLabel="0"
                                rightLabel="1"
                                valueFormatter={(v) => v.toFixed(1)}
                                animationReady={animationReady}
                                onChange={(value) => handleChange(SETTING_KEYS.SIMILARITY_THRESHOLD, value)}
                            />

                            {/* Alpha */}
                            <SliderField
                                settingKey={SETTING_KEYS.ALPHA}
                                value={parseFloat(getValue(SETTING_KEYS.ALPHA) || '0.7')}
                                min={0}
                                max={1}
                                step={0.1}
                                leftLabel="Текст"
                                rightLabel="Вектор"
                                valueFormatter={(v) => v.toFixed(1)}
                                animationReady={animationReady}
                                onChange={(value) => handleChange(SETTING_KEYS.ALPHA, value)}
                            />

                            {/* Reranking */}
                            <div className={styles.fieldGroup}>
                                <ConfigLabel settingKey={SETTING_KEYS.RERANKING_ENABLED} animationReady={animationReady} />
                                <select
                                    className={styles.select}
                                    value={getValue(SETTING_KEYS.RERANKING_ENABLED)}
                                    onChange={(e) => handleChange(SETTING_KEYS.RERANKING_ENABLED, e.target.value)}
                                >
                                    <option value="true">Включено</option>
                                    <option value="false">Отключено</option>
                                </select>
                            </div>

                            {/* Размер и перекрытие фрагментов */}
                            <div className={styles.row}>
                                <NumberInputField
                                    settingKey={SETTING_KEYS.CHUNK_SIZE}
                                    value={getValue(SETTING_KEYS.CHUNK_SIZE)}
                                    error={errors[SETTING_KEYS.CHUNK_SIZE]}
                                    hint="100-2000"
                                    animationReady={animationReady}
                                    onChange={(value) => handleChange(SETTING_KEYS.CHUNK_SIZE, value)}
                                    onBlur={(value) => handleBlur(SETTING_KEYS.CHUNK_SIZE, value)}
                                />
                                <NumberInputField
                                    settingKey={SETTING_KEYS.CHUNK_OVERLAP}
                                    value={getValue(SETTING_KEYS.CHUNK_OVERLAP)}
                                    error={errors[SETTING_KEYS.CHUNK_OVERLAP]}
                                    hint="0-512"
                                    animationReady={animationReady}
                                    onChange={(value) => handleChange(SETTING_KEYS.CHUNK_OVERLAP, value)}
                                    onBlur={(value) => handleBlur(SETTING_KEYS.CHUNK_OVERLAP, value)}
                                />
                            </div>

                            {/* Arrangement */}
                            <div className={styles.fieldGroup}>
                                <ConfigLabel settingKey={SETTING_KEYS.ARRANGEMENT} animationReady={animationReady} />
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
