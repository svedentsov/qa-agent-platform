import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api } from '../api';
import { ChatSession } from '../types';
import { useRouter } from './useRouter';

const CHAT_SESSIONS_QUERY_KEY = ['chatSessions'];

/**
 * Хук для управления сессиями чата с поддержкой поиска на стороне сервера.
 * @param {string} [searchTerm] - Поисковый запрос для фильтрации.
 * @returns Объект с данными о сессиях и отказоустойчивыми функциями-мутациями.
 */
export function useChatSessions(searchTerm?: string) {
    const queryClient = useQueryClient();
    const { sessionId: currentSessionId } = useRouter();
    const queryKey = searchTerm ? [CHAT_SESSIONS_QUERY_KEY, searchTerm] : [CHAT_SESSIONS_QUERY_KEY];
    const baseQueryKey = [CHAT_SESSIONS_QUERY_KEY];

    const { data, ...queryInfo } = useQuery<ChatSession[]>({
        queryKey,
        queryFn: () => api.getChatSessions(searchTerm),
    });

    const createChatMutation = useMutation({
        mutationFn: api.createNewChat,
        onSuccess: (newChat) => {
            queryClient.invalidateQueries({ queryKey: baseQueryKey });
        },
        onError: (error: Error) => {
            toast.error(`Ошибка при создании чата: ${error.message}`);
        }
    });

    const deleteChatMutation = useMutation({
        mutationFn: api.deleteChatSession,
        onSuccess: (_, sessionIdToDelete) => {
            queryClient.invalidateQueries({ queryKey: baseQueryKey });
        },
        onError: (error: Error) => {
            toast.error(`Ошибка при удалении чата: ${error.message}`);
        }
    });

    const renameChatMutation = useMutation({
        mutationFn: api.updateChatName,
        onMutate: async ({ sessionId, newName }) => {
            await queryClient.cancelQueries({ queryKey: baseQueryKey });
            const previousSessions = queryClient.getQueryData<ChatSession[]>(queryKey) ?? [];
            queryClient.setQueryData<ChatSession[]>(queryKey, old =>
                old?.map(session => session.sessionId === sessionId ? { ...session, chatName: newName } : session)
            );
            return { previousSessions };
        },
        onError: (err: Error, variables, context) => {
            if (context?.previousSessions) {
                queryClient.setQueryData(queryKey, context.previousSessions);
            }
            toast.error(`Не удалось переименовать чат: ${err.message}`);
        },
        onSettled: () => {
            queryClient.invalidateQueries({ queryKey: baseQueryKey });
        },
    });

    const setActiveBranchMutation = useMutation({
        mutationFn: api.setActiveBranch,
        onMutate: async ({ sessionId, parentId, childId }) => {
            await queryClient.cancelQueries({ queryKey: baseQueryKey });
            const previousSessions = queryClient.getQueryData<ChatSession[]>(queryKey) ?? [];

            queryClient.setQueryData<ChatSession[]>(queryKey, old =>
                old?.map(session => {
                    if (session.sessionId === sessionId) {
                        return { ...session, activeBranches: { ...(session.activeBranches || {}), [parentId]: childId } };
                    }
                    return session;
                })
            );
            return { previousSessions };
        },
        onError: (err: Error, variables, context) => {
            if (context?.previousSessions) {
                queryClient.setQueryData(queryKey, context.previousSessions);
            }
            toast.error(`Ошибка при выборе ветки: ${err.message}`);
        },
        onSettled: (data, error, variables) => {
            queryClient.invalidateQueries({ queryKey: ['messages', variables.sessionId] });
        },
    });

    return {
        sessions: data ?? [], // <-- КЛЮЧЕВОЕ ИСПРАВЛЕНИЕ: Гарантируем, что всегда возвращается массив.
        ...queryInfo,
        createChat: createChatMutation.mutateAsync,
        deleteChat: deleteChatMutation.mutate,
        renameChat: renameChatMutation.mutate,
        setActiveBranch: setActiveBranchMutation.mutate,
    };
}
