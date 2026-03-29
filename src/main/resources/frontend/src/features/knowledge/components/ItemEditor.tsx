import React, { FC, useCallback } from 'react';
import { ArrowLeft, Save, Loader2 } from 'lucide-react';
import styles from '../KnowledgeBase.module.css';

interface ItemEditorProps {
    title: string;
    content: string;
    isEditingFile: boolean;
    isPending: boolean;
    onTitleChange: (value: string) => void;
    onContentChange: (value: string) => void;
    onSave: () => void;
    onCancel: () => void;
}

export const ItemEditor: FC<ItemEditorProps> = ({
    title,
    content,
    isEditingFile,
    isPending,
    onTitleChange,
    onContentChange,
    onSave,
    onCancel
}) => {
    const handleBack = useCallback(() => {
        // Используем history.back() для корректной работы с историей браузера
        window.history.back();
    }, []);

    return (
        <div className={styles.editorContainer}>
            <div className={styles.editorHeader}>
                <button className={styles.iconBtn} onClick={handleBack} title="Назад"><ArrowLeft size={20}/></button>
                <input
                    className={styles.titleInput}
                    value={title}
                    onChange={e => onTitleChange(e.target.value)}
                    placeholder={isEditingFile ? "Имя файла..." : "Назовите вашу страницу..."}
                    autoFocus
                    disabled={isEditingFile}
                    title={isEditingFile ? "Имя файла нельзя изменить" : ""}
                />
                <button className={styles.saveBtn} onClick={onSave} disabled={isPending}>
                    {isPending ? <Loader2 size={18} className="animate-spin" /> : <Save size={18}/>}
                    <span>Сохранить</span>
                </button>
            </div>
            <textarea
                className={`${styles.markdownArea} customScrollbar`}
                value={content}
                onChange={e => onContentChange(e.target.value)}
                placeholder={isEditingFile ? "Содержимое файла..." : "Текст в формате Markdown..."}
            />
        </div>
    );
};
