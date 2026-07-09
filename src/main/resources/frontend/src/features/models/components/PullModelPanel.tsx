import React, { FC, useState, useEffect } from 'react';
import { createPortal } from 'react-dom';
import { X, Download, CloudDownload } from 'lucide-react';
import * as modelsApi from '../api/modelsApi';
import toast from 'react-hot-toast';
import styles from './PullModelPanel.module.css';

const errorMessage = (error: unknown): string =>
    error instanceof Error && error.message ? error.message : 'Неизвестная ошибка';

interface PullModelPanelProps {
    isOpen: boolean;
    onClose: () => void;
    onPullStarted: (taskId: string, modelName: string) => void;
}

export const PullModelPanel: FC<PullModelPanelProps> = ({ isOpen, onClose, onPullStarted }) => {
    const [modelName, setModelName] = useState('gpt-oss:20b');
    const [isSubmitting, setIsSubmitting] = useState(false);

    useEffect(() => {
        if (isOpen) {
            setModelName('gpt-oss:20b');
            setIsSubmitting(false);
        }
    }, [isOpen]);

    useEffect(() => {
        const handleKeyDown = (e: KeyboardEvent) => {
            if (e.key === 'Escape' && isOpen) {
                onClose();
            }
        };
        if (isOpen) {
            document.addEventListener('keydown', handleKeyDown);
            return () => {
                document.removeEventListener('keydown', handleKeyDown);
            };
        }
    }, [isOpen, onClose]);

    const handlePull = async () => {
        if (!modelName.trim()) return;

        setIsSubmitting(true);
        try {
            const response = await modelsApi.pullModel(modelName.trim());
            toast.success('Загрузка модели запущена');
            onPullStarted(response.taskId, modelName.trim());
            onClose();
        } catch (error) {
            toast.error(`Ошибка запуска: ${errorMessage(error)}`);
            setIsSubmitting(false);
        }
    };

    const panelContent = (
        <>
            <div className={`${styles.overlay} ${isOpen ? styles.visible : ''}`} onClick={onClose} />
            <div
                className={`${styles.panel} ${isOpen ? styles.open : ''}`}
                style={{ transform: isOpen ? 'translateX(0)' : 'translateX(100%)', transition: 'none' }}
            >
                <div className={styles.header}>
                    <div className={styles.headerLeft}>
                        <div className={styles.iconBox}>
                            <CloudDownload size={24} strokeWidth={1.5} />
                        </div>
                        <div className={styles.titleRow}>
                            <h3 className={styles.title}>Скачать модель</h3>
                            <span className={styles.subtitle}>Ollama Library</span>
                        </div>
                    </div>
                    <button className={styles.closeButton} onClick={onClose} aria-label="Закрыть">
                        <X size={20} />
                    </button>
                </div>

                <div className={styles.body}>
                    <div className={styles.fieldGroup}>
                        <label className={styles.label} htmlFor="modelNameInput">Название модели (Tag)</label>
                        <input
                            id="modelNameInput"
                            className={styles.input}
                            value={modelName}
                            onChange={(e) => setModelName(e.target.value)}
                            placeholder="например: gpt-oss:20b"
                            autoFocus
                            onKeyDown={(e) => e.key === 'Enter' && handlePull()}
                        />
                    </div>

                    <div className={styles.helperText}>
                        <p>
                            Введите название модели из библиотеки <a href="https://ollama.com/library" target="_blank" rel="noreferrer">Ollama Library</a>.
                        </p>
                        <p style={{ marginTop: '0.5rem' }}>
                            Модель по умолчанию:
                            <br/>• <span className={styles.codeExample}>gpt-oss:20b</span>
                        </p>
                    </div>
                </div>

                <div className={styles.footer}>
                    <button
                        className={styles.submitButton}
                        onClick={handlePull}
                        disabled={!modelName || isSubmitting}
                    >
                        {isSubmitting ? 'Запуск...' : (
                            <>
                                <Download size={18} /> Начать загрузку
                            </>
                        )}
                    </button>
                </div>
            </div>
        </>
    );

    return createPortal(panelContent, document.body);
};
