/**
 * Модальное окно для создания/редактирования промпта
 * Использует атомарный дизайн: Button, Input, Textarea, Select
 */

import React, { useState, useEffect } from 'react';
import { X, Save } from 'lucide-react';
import { UserPrompt, PromptVariable } from '../types';
import { usePromptStore } from '../store/usePromptStore';
import { Button, Input, Textarea, Select } from '../../../components/elements';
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

    useEffect(() => {
        if (mode === 'edit' && prompt) {
            setName(prompt.name);
            setDescription(prompt.description || '');
            setCategoryId(prompt.categoryId || '');
            setContent(prompt.content);
        } else {
            setName('');
            setDescription('');
            setCategoryId('');
            setContent('');
        }
    }, [mode, prompt, isOpen]);

    // Закрытие по Escape
    useEffect(() => {
        const handleKeyDown = (e: KeyboardEvent) => {
            if (e.key === 'Escape') {
                onClose();
            }
        };

        if (isOpen) {
            document.addEventListener('keydown', handleKeyDown);
            document.body.style.overflow = 'hidden';
        }

        return () => {
            document.removeEventListener('keydown', handleKeyDown);
            document.body.style.overflow = 'auto';
        };
    }, [isOpen, onClose]);

    const handleSave = async () => {
        if (!name.trim() || !content.trim()) {
            return;
        }

        setIsSaving(true);
        try {
            if (mode === 'edit' && prompt) {
                await updatePrompt(prompt.id, {
                    name,
                    description,
                    categoryId: categoryId || undefined,
                    content,
                });
            } else {
                await createPrompt(name, content, categoryId || undefined, description || undefined);
            }
            onClose();
        } catch (error) {
            console.error('Failed to save prompt:', error);
        } finally {
            setIsSaving(false);
        }
    };

    const categoryOptions = [
        { value: '', label: 'Без категории' },
        ...safeCategories.map((cat) => ({
            value: cat.id,
            label: `${cat.icon ? cat.icon + ' ' : ''}${cat.name}`,
        })),
    ];

    if (!isOpen) return null;

    return (
        <div className={styles.overlay} onClick={onClose} role="dialog" aria-modal="true">
            <div className={styles.modal} onClick={(e) => e.stopPropagation()}>
                {/* Header */}
                <div className={styles.header}>
                    <h2 className={styles.title}>
                        {mode === 'create' ? 'Новый промпт' : 'Редактирование промпта'}
                    </h2>
                    <button
                        onClick={onClose}
                        className={styles.closeButton}
                        aria-label="Закрыть окно"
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
                        />
                    </div>

                    {/* Description */}
                    <div className={styles.field}>
                        <label className={styles.label}>Описание</label>
                        <Input
                            value={description}
                            onChange={(e) => setDescription(e.target.value)}
                            placeholder="Краткое описание"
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
                </div>

                {/* Footer */}
                <div className={styles.footer}>
                    <Button variant="ghost" onClick={onClose}>
                        Отмена
                    </Button>
                    <Button
                        variant="primary"
                        onClick={handleSave}
                        disabled={!name.trim() || !content.trim() || isSaving}
                    >
                        {isSaving ? (
                            'Сохранение...'
                        ) : (
                            <>
                                <Save size={16} />
                                Сохранить
                            </>
                        )}
                    </Button>
                </div>
            </div>
        </div>
    );
};