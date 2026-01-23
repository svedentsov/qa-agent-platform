import { useState, useCallback, DragEvent } from 'react';

interface UseChatDragAndDropReturn {
    isDragging: boolean;
    handleDragEnter: (e: DragEvent<HTMLDivElement>) => void;
    handleDragOver: (e: DragEvent<HTMLDivElement>) => void;
    handleDragLeave: (e: DragEvent<HTMLDivElement>) => void;
    handleDrop: (e: DragEvent<HTMLDivElement>) => void;
}

/**
 * Хук для управления логикой Drag-and-Drop файлов в области чата.
 * Изолирует состояние перетаскивания и обработчики событий.
 *
 * @param onFilesDrop - Колбэк, вызываемый при успешном сбросе файлов.
 */
export const useChatDragAndDrop = (
    onFilesDrop: (file: File) => void
): UseChatDragAndDropReturn => {
    const [isDragging, setIsDragging] = useState(false);

    const handleDragEnter = useCallback((e: DragEvent<HTMLDivElement>) => {
        e.preventDefault();
        e.stopPropagation();
        setIsDragging(true);
    }, []);

    const handleDragOver = useCallback((e: DragEvent<HTMLDivElement>) => {
        e.preventDefault();
        e.stopPropagation();
        if (!isDragging) setIsDragging(true);
    }, [isDragging]);

    const handleDragLeave = useCallback((e: DragEvent<HTMLDivElement>) => {
        e.preventDefault();
        e.stopPropagation();

        // Предотвращаем мерцание при переходе курсора на дочерние элементы
        if (e.currentTarget.contains(e.relatedTarget as Node)) {
            return;
        }
        setIsDragging(false);
    }, []);

    const handleDrop = useCallback((e: DragEvent<HTMLDivElement>) => {
        e.preventDefault();
        e.stopPropagation();
        setIsDragging(false);

        if (e.dataTransfer.files && e.dataTransfer.files.length > 0) {
            // Обрабатываем каждый файл через переданный колбэк
            Array.from(e.dataTransfer.files).forEach(file => {
                onFilesDrop(file);
            });
        }
    }, [onFilesDrop]);

    return {
        isDragging,
        handleDragEnter,
        handleDragOver,
        handleDragLeave,
        handleDrop
    };
};
