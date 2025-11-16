import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api } from '../api';
import { ChatSession } from '../types';
import { useRouter } from './useRouter';

const CHAT_SESSIONS_QUERY_KEY = ['chatSessions'];

/**
 * @typedef SortOptions
 * @description Определяет параметры сортировки для списка файлов.
 * @property {string} id - Поле для сортировки.
 * @property {boolean} desc - Направление сортировки (true для DESC).
 */
type SortOptions = {
    id: string;
    desc: boolean;
};

/**
 * Хук для управления сессиями чата с поддержкой поиска на стороне сервера.
 * @param {string} [searchTerm] - Поисковый запрос для фильтрации.
 * @returns Объект с данными о сессиях и отказоустойчивыми функциями-мутациями.
 */
export function useChatSessions(searchTerm?: string) {
    const queryClient = useQueryClient();
    const { sessionId: currentSessionId } = useRouter();

    // Единый ключ для всех запросов сессий, фильтрация передается как параметр
    const queryKey = searchTerm ? [...CHAT_SESSIONS_QUERY_KEY, searchTerm] : CHAT_SESSIONS_QUERY_KEY;

    const { data, ...queryInfo } = useQuery<ChatSession[]>({
        queryKey,
        queryFn: () => api.getChatSessions(searchTerm),
    });

    const createChatMutation = useMutation({
        mutationFn: api.createNewChat,
        onSuccess: (newChat) => {
            // Инвалидируем все запросы сессий, чтобы список обновился
            queryClient.invalidateQueries({ queryKey: CHAT_SESSIONS_QUERY_KEY });
        },
        onError: (error: Error) => {
            toast.error(`Ошибка при создании чата: ${error.message}`);
        }
    });

    const deleteChatMutation = useMutation({
        mutationFn: api.deleteChatSession,
        onSuccess: (_, sessionIdToDelete) => {
            queryClient.invalidateQueries({ queryKey: CHAT_SESSIONS_QUERY_KEY });
        },
        onError: (error: Error) => {
            toast.error(`Ошибка при удалении чата: ${error.message}`);
        }
    });

    const renameChatMutation = useMutation({
        mutationFn: api.updateChatName,
        onMutate: async ({ sessionId, newName }) => {
            // Отменяем все активные запросы, связанные с сессиями, чтобы избежать гонки состояний
            await queryClient.cancelQueries({ queryKey: CHAT_SESSIONS_QUERY_KEY });

            // Обновляем кэш для ВСЕХ запросов сессий, а не только для текущего отфильтрованного
            queryClient.setQueriesData<ChatSession[]>({ queryKey: CHAT_SESSIONS_QUERY_KEY }, (oldData) =>
                oldData?.map(session =>
                    session.sessionId === sessionId ? { ...session, chatName: newName } : session
                ) ?? []
            );
        },
        onError: (err: Error) => {
            toast.error(`Не удалось переименовать чат: ${err.message}`);
        },
        onSettled: () => {
            // Гарантируем консистентность, инвалидируя все запросы сессий после завершения мутации
            queryClient.invalidateQueries({ queryKey: CHAT_SESSIONS_QUERY_KEY });
        },
    });

    const setActiveBranchMutation = useMutation({
        mutationFn: api.setActiveBranch,
        onMutate: async ({ sessionId, parentId, childId }) => {
            // Оптимистичное обновление для UI
            await queryClient.cancelQueries({ queryKey: CHAT_SESSIONS_QUERY_KEY });
            queryClient.setQueriesData<ChatSession[]>({ queryKey: CHAT_SESSIONS_QUERY_KEY }, (oldData) =>
                oldData?.map(session => {
                    if (session.sessionId === sessionId) {
                        return { ...session, activeBranches: { ...(session.activeBranches || {}), [parentId]: childId } };
                    }
                    return session;
                }) ?? []
            );
        },
        onError: (err: Error) => {
            toast.error(`Ошибка при выборе ветки: ${err.message}`);
            queryClient.invalidateQueries({ queryKey: CHAT_SESSIONS_QUERY_KEY }); // Откатываем изменения
        },
        onSettled: (data, error, variables) => {
            // Принудительно обновляем сообщения в чате, так как видимые сообщения изменились
            queryClient.invalidateQueries({ queryKey: ['messages', variables.sessionId] });
        },
    });

    return {
        sessions: data ?? [],
        ...queryInfo,
        createChat: createChatMutation.mutateAsync,
        deleteChat: deleteChatMutation.mutate,
        renameChat: renameChatMutation.mutate,
        setActiveBranch: setActiveBranchMutation.mutate,
    };
}
