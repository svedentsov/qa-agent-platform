import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api } from '../api';
import { ChatSession } from '../types';
import { useRouter } from './useRouter';
import { useSessionStore } from '../state/sessionStore';
import { useRef } from 'react';

const CHAT_SESSIONS_QUERY_KEY = ['chatSessions'];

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

    // Track last reorder request to prevent duplicates
    const lastReorderRef = useRef<string>('');

    const reorderChatsMutation = useMutation({
        mutationFn: async (sessionIds: string[]) => {
            // Prevent duplicate requests
            const requestKey = sessionIds.join(',');
            if (lastReorderRef.current === requestKey) {
                console.log('Skipping duplicate reorder request:', requestKey);
                return;
            }
            lastReorderRef.current = requestKey;
            
            console.log('Reordering chats:', sessionIds);
            try {
                await api.reorderChats(sessionIds);
                console.log('Reorder success');
            } catch (err) {
                console.error('Reorder failed:', err);
                lastReorderRef.current = ''; // Reset on error to allow retry
                throw err;
            }
        },
        onSuccess: () => {
            lastReorderRef.current = '';
            toast.success('Порядок чатов сохранён');
            queryClient.invalidateQueries({ queryKey: CHAT_SESSIONS_QUERY_KEY });
        },
        onError: (error: any) => {
            console.error('Reorder error details:', error);
            lastReorderRef.current = '';
            const message = error?.responseBody?.message || error?.message || 'Неизвестная ошибка';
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
        reorderChats: reorderChatsMutation.mutate,
    };
}
