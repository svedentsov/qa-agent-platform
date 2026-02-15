import React, { FC, useState, useEffect } from 'react';
import { X, Download, CloudDownload } from 'lucide-react';
import * as modelsApi from '../api/modelsApi';
import toast from 'react-hot-toast';
import styles from './PullModelPanel.module.css';

interface PullModelPanelProps {
    isOpen: boolean;
    onClose: () => void;
    onPullStarted: (taskId: string, modelName: string) => void;
}

export const PullModelPanel: FC<PullModelPanelProps> = ({ isOpen, onClose, onPullStarted }) => {
    const [modelName, setModelName] = useState('');
    const [isSubmitting, setIsSubmitting] = useState(false);

    useEffect(() => {
        if (isOpen) {
            setModelName('');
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
        } catch (e: any) {
            toast.error(`Ошибка запуска: ${e.message}`);
            setIsSubmitting(false);
        }
    };

    return (
        <>
            <div className={`${styles.overlay} ${isOpen ? styles.visible : ''}`} onClick={onClose} />
            <div className={`${styles.panel} ${isOpen ? styles.open : ''}`}>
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
                            placeholder="например: llama3:8b"
                            autoFocus
                            onKeyDown={(e) => e.key === 'Enter' && handlePull()}
                        />
                    </div>

                    <div className={styles.helperText}>
                        <p>
                            Введите название модели из библиотеки <a href="https://ollama.com/library" target="_blank" rel="noreferrer">Ollama Library</a>.
                        </p>
                        <p style={{ marginTop: '0.5rem' }}>
                            Популярные модели:
                            <br/>• <span className={styles.codeExample}>llama3</span>
                            <br/>• <span className={styles.codeExample}>mistral</span>
                            <br/>• <span className={styles.codeExample}>gemma:2b</span>
                            <br/>• <span className={styles.codeExample}>qwen:7b</span>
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
};
