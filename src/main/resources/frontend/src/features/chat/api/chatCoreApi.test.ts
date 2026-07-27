import { describe, expect, it, vi } from 'vitest';
import { CHAT_HISTORY_INITIAL_LIMIT, createChatApi } from './chatCoreApi';

describe('chatCoreApi', () => {
    it('loads the server maximum history window when a chat is reopened', async () => {
        const apiClient = vi.fn().mockResolvedValue([]);
        const apiClientVoid = vi.fn().mockResolvedValue(undefined);
        const handleApi = async <T>(apiCall: () => Promise<T>): Promise<T> => apiCall();
        const api = createChatApi({apiClient, apiClientVoid, handleApi});

        await api.fetchMessages('session-1');

        expect(CHAT_HISTORY_INITIAL_LIMIT).toBe(100);
        expect(apiClient).toHaveBeenCalledWith('/chats/session-1/messages?limit=100');
    });
});
