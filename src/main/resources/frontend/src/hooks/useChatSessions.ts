import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api } from '../api';
import { ChatSession } from '../types';
import { useRouter } from './useRouter';
import { useSessionStore } from '../state/sessionStore';

const CHAT_SESSIONS_QUERY_KEY = ['chatSessions'];

/**
 * Хук для управления сессиями чата с поддержкой поиска на стороне сервера.
 * @param {string} [searchTerm] - Поисковый запрос для фильтрации.
 * @returns Объект с данными о сессиях и отказоустойчивыми функциями-мутациями.
 */
export function useChatSessions(searchTerm?: string) {
    const queryClient = useQueryClient();
    const { sessionId: currentSessionId } = useRouter();
    // Подключаем стор для очистки сессии при удалении
    const clearSessionFromStore = useSessionStore(state => state.clearSession);

    // Единый ключ для всех запросов сессий, фильтрация передается как параметр
    const queryKey = searchTerm ? [...CHAT_SESSIONS_QUERY_KEY, searchTerm] : CHAT_SESSIONS_QUERY_KEY;

    const { data, ...queryInfo } = useQuery<ChatSession[]>({
        queryKey,
        queryFn: () => api.getChatSessions(searchTerm),
    });

    const createChatMutation = useMutation({
        mutationFn: api.createNewChat,
        onSuccess: (newChat) => {
            queryClient.setQueryData<ChatSession[]>(CHAT_SESSIONS_QUERY_KEY, (oldSessions) => {
                return [newChat, ...(oldSessions || [])];
            });
            queryClient.invalidateQueries({ queryKey: CHAT_SESSIONS_QUERY_KEY });
        },
        onError: (error: Error) => {
            toast.error(`Ошибка при создании чата: ${error.message}`);
        }
    });

    const deleteChatMutation = useMutation({
        mutationFn: api.deleteChatSession,
        onSuccess: (_, sessionIdToDelete) => {
            // 1. Очищаем сессию из глобального стора (если она была активной или последней активной)
            clearSessionFromStore(sessionIdToDelete);

            // 2. Оптимистично удаляем из кэша React Query
            queryClient.setQueriesData<ChatSession[]>({ queryKey: CHAT_SESSIONS_QUERY_KEY }, (oldData) =>
                oldData?.filter(session => session.sessionId !== sessionIdToDelete) ?? []
            );

            // 3. Инвалидируем для синхронизации
            queryClient.invalidateQueries({ queryKey: CHAT_SESSIONS_QUERY_KEY });
        },
        onError: (error: Error) => {
            toast.error(`Ошибка при удалении чата: ${error.message}`);
        }
    });

    const renameChatMutation = useMutation({
        mutationFn: api.updateChatName,
        onMutate: async ({ sessionId, newName }) => {
            await queryClient.cancelQueries({ queryKey: CHAT_SESSIONS_QUERY_KEY });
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
            queryClient.invalidateQueries({ queryKey: CHAT_SESSIONS_QUERY_KEY });
        },
    });

    const setActiveBranchMutation = useMutation({
        mutationFn: api.setActiveBranch,
        onMutate: async ({ sessionId, parentId, childId }) => {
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
            queryClient.invalidateQueries({ queryKey: CHAT_SESSIONS_QUERY_KEY });
        },
        onSettled: (data, error, variables) => {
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
