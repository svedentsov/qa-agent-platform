/**
 * Хук для работы с редактором страницы/файла Базы знаний
 */
import { useState, useCallback, useEffect, useRef } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../../../api';
import { KnowledgePage } from '../../../types';

interface UseKnowledgeEditorOptions {
    pageId?: string;
    fileId?: string;
    itemType?: 'page' | 'file';
    fileName?: string;
}

interface UseKnowledgeEditorReturn {
    // Состояние
    page: KnowledgePage | null;
    content: string;
    title: string;
    isLoading: boolean;
    isSaving: boolean;
    isDirty: boolean;
    error: string | null;
    itemType: 'page' | 'file';
    
    // Методы
    setTitle: (title: string) => void;
    setContent: (content: string) => void;
    save: (contentOverride?: string) => Promise<void>;
    create: () => Promise<string | null>;
    reset: () => void;
}

/**
 * Хук для управления состоянием редактора страницы/файла Базы знаний
 */
export function useKnowledgeEditor(options: UseKnowledgeEditorOptions = {}): UseKnowledgeEditorReturn {
    const { pageId, fileId, itemType = 'page', fileName } = options;
    const queryClient = useQueryClient();
    
    // Локальное состояние
    const [content, setContent] = useState('');
    const [title, setTitle] = useState('');
    const [isDirty, setIsDirty] = useState(false);
    const [error, setError] = useState<string | null>(null);
    
    // Ref для хранения исходного контента (для сравнения при определении isDirty)
    const initialContentRef = useRef<string>('');
    const initialTitleRef = useRef<string>('');
    // Флаг, что исходный контент установлен
    const isInitializedRef = useRef(false);
    
    // Загрузка страницы
    const { data: page, isLoading: isPageLoading } = useQuery({
        queryKey: ['knowledgePage', pageId],
        queryFn: async () => {
            if (!pageId || itemType !== 'page') return null;
            return api.getKnowledgePageById(pageId);
        },
        enabled: !!pageId && itemType === 'page',
    });
    
    // Загрузка контента файла
    const { data: fileContent, isLoading: isFileLoading } = useQuery({
        queryKey: ['knowledgeFileContent', fileId],
        queryFn: async () => {
            if (!fileId || itemType !== 'file') return null;
            return api.getFileContent(fileId);
        },
        enabled: !!fileId && itemType === 'file',
    });
    
    const isLoading = isPageLoading || isFileLoading;
    
    // Инициализация состояния при загрузке страницы
    useEffect(() => {
        if (page && itemType === 'page') {
            const pageTitle = page.title;
            const pageContent = page.content || '';
            setTitle(pageTitle);
            setContent(pageContent);
            // Сохраняем исходные значения
            initialTitleRef.current = pageTitle;
            initialContentRef.current = pageContent;
            isInitializedRef.current = true;
            setIsDirty(false);
        }
    }, [page, itemType]);
    
    // Инициализация состояния при загрузке файла
    useEffect(() => {
        if (fileContent !== null && fileContent !== undefined && itemType === 'file') {
            const name = fileName || 'Файл';
            setTitle(name);
            setContent(fileContent);
            // Сохраняем исходные значения
            initialTitleRef.current = name;
            initialContentRef.current = fileContent;
            isInitializedRef.current = true;
            setIsDirty(false);
        }
    }, [fileContent, fileName, itemType]);
    
    // Инициализация для новой страницы
    useEffect(() => {
        if (!pageId && !fileId && itemType === 'page' && !isInitializedRef.current) {
            const emptyTitle = '';
            const emptyContent = '';
            initialTitleRef.current = emptyTitle;
            initialContentRef.current = emptyContent;
            isInitializedRef.current = true;
        }
    }, [pageId, fileId, itemType]);
    
    // Сохранение страницы
    const savePageMutation = useMutation({
        mutationFn: async (data: KnowledgePage) => {
            if (data.id) {
                return api.updateKnowledgePage(data.id, data);
            }
            return api.saveKnowledgePage(data);
        },
        onSuccess: (_savedPage, savedPage) => {
            setIsDirty(false);
            // Обновляем исходные значения после сохранения
            initialTitleRef.current = title;
            initialContentRef.current = savedPage.content;
            setContent(savedPage.content);
            queryClient.invalidateQueries({ queryKey: ['knowledgePages'] });
        },
        onError: (err: Error) => {
            setError(err.message);
        },
    });
    
    // Сохранение файла
    const saveFileMutation = useMutation({
        mutationFn: async ({ fileId, content }: { fileId: string; content: string }) => {
            return api.updateFileContent(fileId, content);
        },
        onSuccess: (_savedFile, savedFile) => {
            setIsDirty(false);
            // Обновляем исходные значения после сохранения
            initialContentRef.current = savedFile.content;
            setContent(savedFile.content);
            queryClient.invalidateQueries({ queryKey: ['knowledgeFileContent', fileId] });
            queryClient.invalidateQueries({ queryKey: ['files'] });
        },
        onError: (err: Error) => {
            setError(err.message);
        },
    });
    
    // Создание новой страницы
    const createMutation = useMutation({
        mutationFn: async (data: KnowledgePage) => {
            return api.saveKnowledgePage(data);
        },
        onSuccess: () => {
            setIsDirty(false);
            queryClient.invalidateQueries({ queryKey: ['knowledgePages'] });
        },
        onError: (err: Error) => {
            setError(err.message);
        },
    });
    
    // Обработчик изменения контента
    const handleContentChange = useCallback((newContent: string) => {
        setContent(newContent);
        // isDirty определяется сравнением с исходным контентом
        setIsDirty(newContent !== initialContentRef.current || title !== initialTitleRef.current);
    }, [title]);
    
    // Обработчик изменения заголовка
    const handleTitleChange = useCallback((newTitle: string) => {
        setTitle(newTitle);
        // isDirty определяется сравнением с исходным заголовком
        setIsDirty(newTitle !== initialTitleRef.current || content !== initialContentRef.current);
    }, [content]);
    
    // Сохранение
    const save = useCallback(async (contentOverride?: string) => {
        setError(null);
        const contentToSave = contentOverride ?? content;
        
        if (itemType === 'file' && fileId) {
            await saveFileMutation.mutateAsync({ fileId, content: contentToSave });
        } else if (itemType === 'page' && pageId) {
            await savePageMutation.mutateAsync({
                id: pageId,
                title,
                content: contentToSave,
            });
        }
    }, [itemType, fileId, pageId, title, content, saveFileMutation, savePageMutation]);
    
    // Создание новой страницы
    const create = useCallback(async () => {
        if (itemType !== 'page') return null;
        
        setError(null);
        const result = await createMutation.mutateAsync({
            title: title || 'Новая страница',
            content,
        });
        return result.id;
    }, [title, content, createMutation, itemType]);
    
    // Сброс состояния
    const reset = useCallback(() => {
        if (itemType === 'page' && page) {
            setTitle(page.title);
            setContent(page.content || '');
        } else if (itemType === 'file' && fileContent !== null && fileContent !== undefined) {
            setTitle(fileName || 'Файл');
            setContent(fileContent);
        } else {
            setTitle('');
            setContent('');
        }
        setIsDirty(false);
        setError(null);
    }, [page, fileContent, fileName, itemType]);
    
    return {
        page: page || null,
        content,
        title,
        isLoading,
        isSaving: savePageMutation.isPending || saveFileMutation.isPending || createMutation.isPending,
        isDirty,
        error,
        itemType,
        setTitle: handleTitleChange,
        setContent: handleContentChange,
        save,
        create,
        reset,
    };
}

export default useKnowledgeEditor;
