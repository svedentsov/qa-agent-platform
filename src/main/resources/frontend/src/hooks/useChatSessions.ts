import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api } from '../api';
import { ChatSession } from '../types';
import { useRouter } from './useRouter';
import { useSessionStore } from '../state/sessionStore';
import { useRef } from 'react';

const CHAT_SESSIONS_QUERY_KEY = ['chatSessions'];

const isRecord = (value: unknown): value is Record<string, unknown> =>
    typeof value === 'object' && value !== null;

const reorderErrorMessage = (error: unknown): string => {
    if (!isRecord(error)) {
        return 'Неизвестная ошибка';
    }
    const responseBody = error.responseBody;
    if (isRecord(responseBody) && typeof responseBody.message === 'string' && responseBody.message.trim()) {
        return responseBody.message.trim();
    }
    return typeof error.message === 'string' && error.message.trim()
        ? error.message.trim()
        : 'Неизвестная ошибка';
};

export function useChatSessions(searchTerm?: string) {
    const queryClient = useQueryClient();
    const { sessionId: currentSessionId } = useRouter();
    const clearSessionFromStore = useSessionStore(state => state.clearSession);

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
            clearSessionFromStore(sessionIdToDelete);
            queryClient.setQueriesData<ChatSession[]>({ queryKey: CHAT_SESSIONS_QUERY_KEY }, (oldData) =>
                oldData?.filter(session => session.sessionId !== sessionIdToDelete) ?? []
            );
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

    const setChatPinnedMutation = useMutation({
        mutationFn: api.setChatPinned,
        onMutate: async ({ sessionId, pinned }) => {
            await queryClient.cancelQueries({ queryKey: CHAT_SESSIONS_QUERY_KEY });
            queryClient.setQueriesData<ChatSession[]>({ queryKey: CHAT_SESSIONS_QUERY_KEY }, (oldData) =>
                oldData?.map(session =>
                    session.sessionId === sessionId ? { ...session, pinned } : session
                ) ?? []
            );
        },
        onSuccess: (_, variables) => {
            toast.success(variables.pinned ? 'Чат закреплён' : 'Чат откреплён');
        },
        onError: (err: Error) => {
            toast.error(`Не удалось обновить закрепление чата: ${err.message}`);
        },
        onSettled: () => {
            queryClient.invalidateQueries({ queryKey: CHAT_SESSIONS_QUERY_KEY });
        },
    });

    // Запоминаем последний запрос сортировки, чтобы не отправлять дубли.
    const lastReorderRef = useRef<string>('');

    const reorderChatsMutation = useMutation({
        mutationFn: async (sessionIds: string[]) => {
            const requestKey = sessionIds.join(',');
            if (lastReorderRef.current === requestKey) {
                return;
            }
            lastReorderRef.current = requestKey;

            try {
                await api.reorderChats(sessionIds);
            } catch (err) {
                console.error('Не удалось сохранить порядок чатов:', err);
                // Сбрасываем ключ после ошибки, чтобы пользователь мог повторить сохранение.
                lastReorderRef.current = '';
                throw err;
            }
        },
        onSuccess: () => {
            lastReorderRef.current = '';
            toast.success('Порядок чатов сохранён');
            queryClient.invalidateQueries({ queryKey: CHAT_SESSIONS_QUERY_KEY });
        },
        onError: (error: Error) => {
            console.error('Подробности ошибки сохранения порядка чатов:', error);
            lastReorderRef.current = '';
            const message = reorderErrorMessage(error);
            toast.error(`Ошибка сохранения порядка: ${message}`);
        },
    });

    return {
        sessions: data ?? [],
        ...queryInfo,
        createChat: createChatMutation.mutateAsync,
        deleteChat: deleteChatMutation.mutate,
        renameChat: renameChatMutation.mutate,
        setActiveBranch: setActiveBranchMutation.mutate,
        setChatPinned: setChatPinnedMutation.mutate,
        reorderChats: reorderChatsMutation.mutate,
    };
}
