import type { ChatBranchOption, ChatSession, ServerMessageDto } from '../types/chatTypes';

export const CHAT_HISTORY_INITIAL_LIMIT = 100;

type ApiClient = <T>(endpoint: string, options?: RequestInit) => Promise<T>;
type ApiClientVoid = (endpoint: string, options?: RequestInit) => Promise<void>;
type HandleApi = <T>(apiCall: () => Promise<T>) => Promise<T>;

export interface ActiveBranchResponse {
    activeBranchId: string;
}

interface ChatApiDependencies {
    apiClient: ApiClient;
    apiClientVoid: ApiClientVoid;
    handleApi: HandleApi;
}

export const createChatApi = ({apiClient, apiClientVoid, handleApi}: ChatApiDependencies) => ({
    getChatSessions: (query?: string) => {
        const endpoint = query ? `/chats?query=${encodeURIComponent(query)}` : '/chats';
        return handleApi(() => apiClient<ChatSession[]>(endpoint));
    },
    createNewChat: () => handleApi(() => apiClient<ChatSession>('/chats', {method: 'POST'})),
    updateChatName: (params: { sessionId: string; newName: string }) => handleApi(() => apiClientVoid(`/chats/${params.sessionId}`, {
        method: 'PUT',
        body: JSON.stringify({newName: params.newName})
    })),
    fetchMessages: (sessionId: string): Promise<ServerMessageDto[]> =>
        handleApi(() => apiClient<ServerMessageDto[]>(
            `/chats/${sessionId}/messages?limit=${CHAT_HISTORY_INITIAL_LIMIT}`,
        )),
    getChatBranches: (sessionId: string): Promise<ChatBranchOption[]> =>
        handleApi(() => apiClient<ChatBranchOption[]>(`/chats/${sessionId}/branches`)),
    deleteChatSession: (sessionId: string) => handleApi(() => apiClientVoid(`/chats/${sessionId}`, {method: 'DELETE'})),
    updateMessage: (params: { messageId: string; newContent: string }) => handleApi(() => apiClientVoid(`/messages/${params.messageId}`, {
        method: 'PUT',
        body: JSON.stringify({newContent: params.newContent})
    })),
    deleteMessage: (messageId: string) => handleApi(() => apiClientVoid(`/messages/${messageId}`, {method: 'DELETE'})),
    sendFeedback: (params: { requestId: string; isHelpful: boolean }) => handleApi(() => apiClientVoid('/feedback', {
        method: 'POST',
        body: JSON.stringify({requestId: params.requestId, isHelpful: params.isHelpful})
    })),
    setActiveBranch: (params: { sessionId: string; parentId?: string; childId: string }) => handleApi(() => apiClient<ActiveBranchResponse>(`/chats/${params.sessionId}/active-branch`, {
        method: 'PUT',
        body: JSON.stringify({parentMessageId: params.parentId, activeChildId: params.childId})
    })),
    setChatPinned: (params: { sessionId: string; pinned: boolean }) => handleApi(() => apiClientVoid(`/chats/${params.sessionId}/pin`, {
        method: 'PUT',
        body: JSON.stringify({pinned: params.pinned})
    })),
    reorderChats: (sessionIds: string[]) => handleApi(() => apiClientVoid('/chats/reorder', {
        method: 'PUT',
        body: JSON.stringify(sessionIds)
    })),
});
