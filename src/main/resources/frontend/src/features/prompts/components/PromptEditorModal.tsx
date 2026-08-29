/**
 * Модальное окно для создания/редактирования промпта
 * Использует атомарный дизайн: Button, Input, Textarea, Select
 */

import React, { useState, useEffect, useCallback, useMemo } from 'react';
import { X, Save } from 'lucide-react';
import toast from 'react-hot-toast';
import { UserPrompt } from '../types';
import { usePromptStore } from '../store/usePromptStore';
import { Button, Input, Textarea, Select } from '../../../components/elements';
import { confirmAction } from '@/components/confirmation/confirmAction';
import { acquireBodyClass } from '@/security/cspBodyClasses';
import styles from './PromptEditorModal.module.css';

interface PromptEditorModalProps {
    isOpen: boolean;
    mode: 'create' | 'edit';
    prompt?: UserPrompt | null;
    onClose: () => void;
}

export const PromptEditorModal: React.FC<PromptEditorModalProps> = ({
    isOpen,
    mode,
    prompt,
    onClose,
}) => {
    const { categories, createPrompt, updatePrompt } = usePromptStore();
    const safeCategories = categories ?? [];
    
    const [name, setName] = useState('');
    const [description, setDescription] = useState('');
    const [categoryId, setCategoryId] = useState<string>('');
    const [content, setContent] = useState('');
    const [isSaving, setIsSaving] = useState(false);
    const [saveError, setSaveError] = useState<string | null>(null);

    const initialValues = useMemo(() => {
        if (mode === 'edit' && prompt) {
            return {
                name: prompt.name,
                description: prompt.description || '',
                categoryId: prompt.categoryId || '',
                content: prompt.content,
            };
        }

        return {
            name: '',
            description: '',
            categoryId: '',
            content: '',
        };
    }, [mode, prompt]);

    const isDirty = useMemo(() => (
        name !== initialValues.name ||
        description !== initialValues.description ||
        categoryId !== initialValues.categoryId ||
        content !== initialValues.content
    ), [categoryId, content, description, initialValues, name]);

    const requestClose = useCallback(async () => {
        if (isSaving) {
            return;
        }

        if (isDirty && !await confirmAction('Закрыть окно без сохранения изменений?')) {
            return;
        }

        onClose();
    }, [isDirty, isSaving, onClose]);

    useEffect(() => {
        setName(initialValues.name);
        setDescription(initialValues.description);
        setCategoryId(initialValues.categoryId);
        setContent(initialValues.content);
        setSaveError(null);
    }, [initialValues, isOpen]);

    // Закрытие по Escape
    useEffect(() => {
        let releaseScrollLock = () => undefined;
        const handleKeyDown = (e: KeyboardEvent) => {
            if (e.key === 'Escape') {
                requestClose();
            }
        };

        if (isOpen) {
            document.addEventListener('keydown', handleKeyDown);
            releaseScrollLock = acquireBodyClass('qa-body-scroll-locked');
        }

        return () => {
            document.removeEventListener('keydown', handleKeyDown);
            releaseScrollLock();
        };
    }, [isOpen, requestClose]);

    const handleSave = async () => {
        if (!name.trim() || !content.trim()) {
            return;
        }

        setIsSaving(true);
        setSaveError(null);
        try {
            if (mode === 'edit' && prompt) {
                await updatePrompt(prompt.id, {
                    name: name.trim(),
                    description: description.trim(),
                    categoryId: categoryId || undefined,
                    clearCategory: !categoryId,
                    content: content.trim(),
                });
            } else {
                await createPrompt(name.trim(), content.trim(), categoryId || undefined, description.trim() || undefined);
            }
            toast.success(mode === 'edit' ? 'Промпт обновлен' : 'Промпт создан');
            onClose();
        } catch (error) {
            console.error('Не удалось сохранить промпт:', error);
            const message = error instanceof Error ? error.message : 'Не удалось сохранить промпт';
            setSaveError(message);
            toast.error(message);
        } finally {
            setIsSaving(false);
        }
    };

    const categoryOptions = [
        { value: '', label: 'Без категории' },
        ...safeCategories.map((cat) => ({
            value: cat.id,
            label: cat.name,
        })),
    ];

    if (!isOpen) return null;

    return (
        <div className={styles.overlay} onClick={requestClose} role="dialog" aria-modal="true">
            <div className={styles.modal} onClick={(e) => e.stopPropagation()}>
                {/* Header */}
                <div className={styles.header}>
                    <h2 className={styles.title}>
                        {mode === 'create' ? 'Новый промпт' : 'Редактирование промпта'}
                    </h2>
                    <button
                        onClick={requestClose}
                        className={styles.closeButton}
                        aria-label="Закрыть окно"
                        disabled={isSaving}
                    >
                        <X size={20} />
                    </button>
                </div>

                {/* Content */}
                <div className={styles.content}>
                    {/* Name */}
                    <div className={styles.field}>
                        <label className={styles.label}>
                            Название <span className={styles.required}>*</span>
                        </label>
                        <Input
                            value={name}
                            onChange={(e) => setName(e.target.value)}
                            placeholder="Название промпта"
                            maxLength={255}
                        />
                    </div>

                    {/* Description */}
                    <div className={styles.field}>
                        <label className={styles.label}>Описание</label>
                        <Input
                            value={description}
                            onChange={(e) => setDescription(e.target.value)}
                            placeholder="Краткое описание"
                            maxLength={1000}
                        />
                    </div>

                    {/* Category */}
                    <div className={styles.field}>
                        <label className={styles.label}>Категория</label>
                        <Select
                            value={categoryId}
                            onChange={(e) => setCategoryId(e.target.value)}
                            options={categoryOptions}
                        />
                    </div>

                    {/* Content */}
                    <div className={styles.field}>
                        <label className={styles.label}>
                            Содержимое <span className={styles.required}>*</span>
                        </label>
                        <div className={styles.hint}>
                            Используйте {'{{имя_переменной}}'} для вставки переменных
                        </div>
                        <Textarea
                            value={content}
                            onChange={(e) => setContent(e.target.value)}
                            placeholder="Текст промпта..."
                            rows={12}
                            className={styles.contentTextarea}
                        />
                    </div>

                    {saveError && (
                        <div className={styles.errorMessage} role="alert">
                            {saveError}
                        </div>
                    )}
                </div>

                {/* Footer */}
                <div className={styles.footer}>
                    <Button variant="ghost" onClick={requestClose} disabled={isSaving}>
                        Отмена
                    </Button>
                    <Button
                        variant="primary"
                        onClick={handleSave}
                        disabled={!name.trim() || !content.trim() || isSaving}
                        loading={isSaving}
                    >
                        <Save size={16} />
                        Сохранить
                    </Button>
                </div>
            </div>
        </div>
    );
};
