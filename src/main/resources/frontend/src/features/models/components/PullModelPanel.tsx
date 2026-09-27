import React, { FC, useEffect, useRef, useState } from 'react';
import { CloudDownload, Download } from 'lucide-react';
import { DetailsDrawer } from '../../../components/details-drawer/DetailsDrawer';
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
    const modelNameInputRef = useRef<HTMLInputElement>(null);

    useEffect(() => {
        if (!isOpen) return undefined;

        setModelName('gpt-oss:20b');
        setIsSubmitting(false);

        // DetailsDrawer focuses its close button as the modal opens. Focus the
        // model field on the following frame to preserve this panel's input focus.
        const focusFrame = window.requestAnimationFrame(() => {
            window.requestAnimationFrame(() => {
                modelNameInputRef.current?.focus({ preventScroll: true });
            });
        });

        return () => window.cancelAnimationFrame(focusFrame);
    }, [isOpen]);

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

    return (
        <DetailsDrawer
            open={isOpen}
            onOpenChange={(open) => {
                if (!open) onClose();
            }}
            title={(
                <div className={styles.headerLeft}>
                    <div className={styles.iconBox}>
                        <CloudDownload size={24} strokeWidth={1.5} />
                    </div>
                    <div className={styles.titleRow}>
                        <h3 className={styles.title}>Скачать модель</h3>
                        <span className={styles.subtitle}>Ollama Library</span>
                    </div>
                </div>
            )}
            ariaLabel="Скачать модель"
            closeLabel="Закрыть"
            width={500}
            modalType="modal"
            closeOnBackdrop
            footerClassName={styles.footer}
            actions={(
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
            )}
        >
            <div className={styles.body}>
                <div className={styles.fieldGroup}>
                    <label className={styles.label} htmlFor="modelNameInput">Название модели (Tag)</label>
                    <input
                        ref={modelNameInputRef}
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
        </DetailsDrawer>
    );
};
