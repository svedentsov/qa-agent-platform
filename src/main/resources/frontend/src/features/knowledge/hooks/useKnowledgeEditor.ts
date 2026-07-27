/**
 * Хук для работы с редактором страницы/файла Базы знаний
 */
import { useState, useCallback, useEffect, useRef } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../../../api';
import { KnowledgePage } from '../../../types';
import { useKnowledgeStore } from '../store/useKnowledgeStore';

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
    hasLoadFailure: boolean;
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
    const selectedSpaceId = useKnowledgeStore((state) => state.selectedSpaceId);
    
    // Локальное состояние
    const [content, setContentState] = useState('');
    const [title, setTitleState] = useState('');
    const [isDirty, setIsDirty] = useState(false);
    const [error, setError] = useState<string | null>(null);
    
    // Ref для хранения исходного контента (для сравнения при определении isDirty)
    const initialContentRef = useRef<string>('');
    const initialTitleRef = useRef<string>('');
    const contentRef = useRef<string>('');
    const titleRef = useRef<string>('');
    const initializedPageIdRef = useRef<string | null>(null);
    const initializedFileIdRef = useRef<string | null>(null);
    // Флаг, что исходный контент установлен
    const isInitializedRef = useRef(false);

    const setContentValue = useCallback((newContent: string) => {
        contentRef.current = newContent;
        setContentState(newContent);
    }, []);

    const setTitleValue = useCallback((newTitle: string) => {
        titleRef.current = newTitle;
        setTitleState(newTitle);
    }, []);

    const updateDirty = useCallback((newTitle: string, newContent: string) => {
        setIsDirty(newTitle !== initialTitleRef.current || newContent !== initialContentRef.current);
    }, []);
    
    // Загрузка страницы
    const { data: loadedPage, isLoading: isPageLoading, isError: isPageError } = useQuery({
        queryKey: ['knowledgePage', pageId],
        queryFn: async () => {
            if (!pageId || itemType !== 'page') return null;
            return api.getKnowledgePageById(pageId);
        },
        enabled: !!pageId && itemType === 'page',
    });
    const page = pageId && itemType === 'page' ? loadedPage ?? null : null;
    
    // Загрузка контента файла
    const { data: fileContent, isLoading: isFileLoading, isError: isFileError } = useQuery({
        queryKey: ['knowledgeFileContent', fileId],
        queryFn: async () => {
            if (!fileId || itemType !== 'file') return null;
            return api.getFileContent(fileId);
        },
        enabled: !!fileId && itemType === 'file',
    });
    
    const isLoading = isPageLoading || isFileLoading;
    const hasLoadFailure = (itemType === 'page' && Boolean(pageId) && isPageError)
        || (itemType === 'file' && Boolean(fileId) && isFileError);
    
    // Инициализация состояния при загрузке страницы
    useEffect(() => {
        if (page && itemType === 'page') {
            const pageKey = `page:${page.id || pageId || '__page__'}`;
            if (initializedPageIdRef.current === pageKey) {
                return;
            }
            const pageTitle = page.title;
            const pageContent = page.content || '';
            setTitleValue(pageTitle);
            setContentValue(pageContent);
            // Сохраняем исходные значения
            initialTitleRef.current = pageTitle;
            initialContentRef.current = pageContent;
            initializedPageIdRef.current = pageKey;
            initializedFileIdRef.current = null;
            isInitializedRef.current = true;
            setIsDirty(false);
        }
    }, [page, pageId, itemType, setTitleValue, setContentValue]);
    
    // Инициализация состояния при загрузке файла
    useEffect(() => {
        if (fileContent !== null && fileContent !== undefined && itemType === 'file') {
            const fileKey = `file:${fileId || '__file__'}`;
            if (initializedFileIdRef.current === fileKey) {
                return;
            }
            const name = fileName || 'Файл';
            setTitleValue(name);
            setContentValue(fileContent);
            // Сохраняем исходные значения
            initialTitleRef.current = name;
            initialContentRef.current = fileContent;
            initializedFileIdRef.current = fileKey;
            initializedPageIdRef.current = null;
            isInitializedRef.current = true;
            setIsDirty(false);
        }
    }, [fileContent, fileName, fileId, itemType, setTitleValue, setContentValue]);
    
    // Инициализация для новой страницы
    useEffect(() => {
        if (!pageId && !fileId && itemType === 'page' && initializedPageIdRef.current !== 'page:new') {
            const emptyTitle = '';
            const emptyContent = '';
            initialTitleRef.current = emptyTitle;
            initialContentRef.current = emptyContent;
            setTitleValue(emptyTitle);
            setContentValue(emptyContent);
            initializedPageIdRef.current = 'page:new';
            initializedFileIdRef.current = null;
            isInitializedRef.current = true;
            setIsDirty(false);
        }
    }, [pageId, fileId, itemType, setTitleValue, setContentValue]);
    
    // Сохранение страницы
    const savePageMutation = useMutation({
        mutationFn: async (data: KnowledgePage) => {
            if (data.id) {
                return api.updateKnowledgePage(data.id, data);
            }
            return api.saveKnowledgePage(data);
        },
        onSuccess: (savedPage) => {
            setIsDirty(false);
            // Обновляем исходные значения после сохранения
            initialTitleRef.current = savedPage.title;
            initialContentRef.current = savedPage.content;
            setTitleValue(savedPage.title);
            setContentValue(savedPage.content);
            if (savedPage.id) {
                queryClient.setQueryData(['knowledgePage', savedPage.id], savedPage);
            }
            queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] });
            queryClient.invalidateQueries({ queryKey: ['knowledge-page-tree'] });
            queryClient.invalidateQueries({ queryKey: ['knowledgeSpaces'] });
            queryClient.invalidateQueries({ queryKey: ['space-pages'] });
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
            setContentValue(savedFile.content);
            queryClient.invalidateQueries({ queryKey: ['knowledgeFileContent', fileId] });
            queryClient.invalidateQueries({ queryKey: ['files'] });
            queryClient.invalidateQueries({ queryKey: ['knowledge-page-tree'] });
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
            queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] });
            queryClient.invalidateQueries({ queryKey: ['knowledge-page-tree'] });
            queryClient.invalidateQueries({ queryKey: ['knowledgeSpaces'] });
            queryClient.invalidateQueries({ queryKey: ['space-pages'] });
        },
        onError: (err: Error) => {
            setError(err.message);
        },
    });
    
    // Обработчик изменения контента
    const handleContentChange = useCallback((newContent: string) => {
        setContentValue(newContent);
        // isDirty определяется сравнением с исходным контентом
        updateDirty(titleRef.current, newContent);
    }, [setContentValue, updateDirty]);
    
    // Обработчик изменения заголовка
    const handleTitleChange = useCallback((newTitle: string) => {
        setTitleValue(newTitle);
        // isDirty определяется сравнением с исходным заголовком
        updateDirty(newTitle, contentRef.current);
    }, [setTitleValue, updateDirty]);
    
    // Сохранение
    const save = useCallback(async (contentOverride?: string) => {
        setError(null);
        const contentToSave = contentOverride ?? contentRef.current;
        
        if (itemType === 'file' && fileId) {
            await saveFileMutation.mutateAsync({ fileId, content: contentToSave });
        } else if (itemType === 'page' && pageId) {
            await savePageMutation.mutateAsync({
                id: pageId,
                title: titleRef.current,
                content: contentToSave,
                spaceId: page?.spaceId,
                editRevision: page?.editRevision,
            });
        }
    }, [itemType, fileId, pageId, page?.spaceId, page?.editRevision, saveFileMutation, savePageMutation]);
    
    // Создание новой страницы
    const create = useCallback(async () => {
        if (itemType !== 'page') return null;
        
        setError(null);
        const result = await createMutation.mutateAsync({
            title: titleRef.current || 'Новая страница',
            content: contentRef.current,
            spaceId: selectedSpaceId ?? null,
        });
        return result.id ?? null;
    }, [createMutation, itemType, selectedSpaceId]);
    
    // Сброс состояния
    const reset = useCallback(() => {
        if (itemType === 'page' && page) {
            setTitleValue(page.title);
            setContentValue(page.content || '');
        } else if (itemType === 'file' && fileContent !== null && fileContent !== undefined) {
            setTitleValue(fileName || 'Файл');
            setContentValue(fileContent);
        } else {
            setTitleValue('');
            setContentValue('');
        }
        setIsDirty(false);
        setError(null);
    }, [page, fileContent, fileName, itemType, setTitleValue, setContentValue]);
    
    return {
        page: page || null,
        content,
        title,
        isLoading,
        isSaving: savePageMutation.isPending || saveFileMutation.isPending || createMutation.isPending,
        isDirty,
        error,
        hasLoadFailure,
        itemType,
        setTitle: handleTitleChange,
        setContent: handleContentChange,
        save,
        create,
        reset,
    };
}

export default useKnowledgeEditor;
