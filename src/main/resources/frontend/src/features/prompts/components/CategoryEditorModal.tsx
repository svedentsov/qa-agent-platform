import React, { useEffect, useMemo, useState } from 'react';
import { Save, X } from 'lucide-react';
import toast from 'react-hot-toast';
import { Button, Input } from '../../../components/elements';
import { PromptCategory } from '../types';
import { usePromptStore } from '../store/usePromptStore';
import styles from './CategoryEditorModal.module.css';

interface CategoryEditorModalProps {
    isOpen: boolean;
    mode: 'create' | 'edit';
    category?: PromptCategory | null;
    onClose: () => void;
}

export const CategoryEditorModal: React.FC<CategoryEditorModalProps> = ({
    isOpen,
    mode,
    category,
    onClose,
}) => {
    const { createCategory, updateCategory } = usePromptStore();
    const [name, setName] = useState('');
    const [description, setDescription] = useState('');
    const [isSaving, setIsSaving] = useState(false);
    const [error, setError] = useState<string | null>(null);
    const [isCloseConfirmOpen, setIsCloseConfirmOpen] = useState(false);

    const initialValues = useMemo(() => ({
        name: mode === 'edit' && category ? category.name : '',
        description: mode === 'edit' && category ? category.description || '' : '',
    }), [category, mode]);

    useEffect(() => {
        if (!isOpen) return;
        setName(initialValues.name);
        setDescription(initialValues.description);
        setError(null);
        setIsCloseConfirmOpen(false);
    }, [initialValues, isOpen]);

    const isDirty = name !== initialValues.name || description !== initialValues.description;

    const requestClose = () => {
        if (isSaving) return;
        if (isDirty) {
            setIsCloseConfirmOpen(true);
            return;
        }
        onClose();
    };

    const closeWithoutSaving = () => {
        setIsCloseConfirmOpen(false);
        onClose();
    };

    const handleSave = async () => {
        if (!name.trim()) return;

        setIsSaving(true);
        setError(null);
        try {
            const payload = {
                name: name.trim(),
                description: description.trim() || undefined,
            };

            if (mode === 'edit' && category) {
                await updateCategory(category.id, payload);
                toast.success('Категория обновлена');
            } else {
                await createCategory(payload);
                toast.success('Категория создана');
            }
            onClose();
        } catch (saveError) {
            const message = saveError instanceof Error ? saveError.message : 'Не удалось сохранить категорию';
            setError(message);
            toast.error(message);
        } finally {
            setIsSaving(false);
        }
    };

    if (!isOpen) return null;

    return (
        <div className={styles.overlay} onClick={requestClose} role="dialog" aria-modal="true">
            <div className={styles.modal} onClick={(event) => event.stopPropagation()}>
                <div className={styles.header}>
                    <h2 className={styles.title}>
                        {isCloseConfirmOpen ? 'Несохраненные изменения' : mode === 'create' ? 'Новая категория' : 'Редактирование категории'}
                    </h2>
                    <button
                        type="button"
                        className={styles.closeButton}
                        aria-label="Закрыть окно"
                        onClick={requestClose}
                        disabled={isSaving}
                    >
                        <X size={20} />
                    </button>
                </div>

                {isCloseConfirmOpen ? (
                    <>
                        <div className={styles.content}>
                            <p className={styles.confirmText}>Закрыть окно без сохранения изменений?</p>
                        </div>

                        <div className={styles.footer}>
                            <Button variant="ghost" onClick={() => setIsCloseConfirmOpen(false)} disabled={isSaving}>
                                Остаться
                            </Button>
                            <Button variant="danger" onClick={closeWithoutSaving} disabled={isSaving}>
                                Закрыть без сохранения
                            </Button>
                        </div>
                    </>
                ) : (
                    <>
                        <div className={styles.content}>
                            <div className={styles.field}>
                                <label className={styles.label}>
                                    Название <span className={styles.required}>*</span>
                                </label>
                                <Input
                                    value={name}
                                    onChange={(event) => setName(event.target.value)}
                                    placeholder="Название категории"
                                    maxLength={255}
                                />
                            </div>

                            <div className={styles.field}>
                                <label className={styles.label}>Описание</label>
                                <Input
                                    value={description}
                                    onChange={(event) => setDescription(event.target.value)}
                                    placeholder="Краткое описание"
                                    maxLength={1000}
                                />
                            </div>

                            {error && (
                                <div className={styles.errorMessage} role="alert">
                                    {error}
                                </div>
                            )}
                        </div>

                        <div className={styles.footer}>
                            <Button variant="ghost" onClick={requestClose} disabled={isSaving}>
                                Отмена
                            </Button>
                            <Button
                                variant="primary"
                                onClick={handleSave}
                                disabled={!name.trim() || isSaving}
                                loading={isSaving}
                            >
                                <Save size={16} />
                                Сохранить
                            </Button>
                        </div>
                    </>
                )}
            </div>
        </div>
    );
};
