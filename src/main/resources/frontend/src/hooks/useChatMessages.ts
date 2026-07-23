import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { api } from '../api';
import { Message, ServerMessageDto } from '../types';
import toast from 'react-hot-toast';
import { normalizeGenerationStats } from '../features/chat/utils/generationStats';

export const transformMessageDtoToModel = (dto: ServerMessageDto): Message => ({
  id: dto.id,
  taskId: dto.taskId,
  requestId: dto.requestId,
  parentId: dto.parentId ?? undefined,
  branchId: dto.branchId,
  turnId: dto.turnId,
  type: dto.role === 'USER' ? 'user' : 'assistant',
  text: dto.content,
  createdAt: dto.createdAt,
  sources: dto.sourceCitations,
  queryFormationHistory: dto.queryFormationHistory,
  finalPrompt: dto.finalPrompt,
  trustScoreReport: dto.trustScoreReport,
  validationReport: dto.validationReport,
  generationStats: normalizeGenerationStats(dto.generationStats),
  attachments: dto.attachments,
  promptUsages: dto.promptUsages,
  workflowTrace: dto.workflowTrace,
  runtimeStatus: dto.runtimeStatus,
  interactionMode: dto.interactionMode,
  isStreaming: false,
});

const hasItems = <T,>(items?: T[]): boolean => Array.isArray(items) && items.length > 0;

export const mergeTransientMessageState = (serverMessages: Message[], cachedMessages: Message[]): Message[] => {
    if (cachedMessages.length === 0) {
        return serverMessages;
    }

    const usedCachedIndexes = new Set<number>();

    const findCachedAssistant = (message: Message): Message | undefined => {
        const findBy = (predicate: (cached: Message) => boolean) => {
            const index = cachedMessages.findIndex((cached, cachedIndex) =>
                !usedCachedIndexes.has(cachedIndex)
                && cached.type === 'assistant'
                && predicate(cached)
                && (hasItems(cached.thinkingProcess) || hasItems(cached.workflowTrace))
            );
            if (index === -1) {
                return undefined;
            }
            usedCachedIndexes.add(index);
            return cachedMessages[index];
        };

        return findBy(cached => Boolean(message.taskId && cached.taskId === message.taskId))
            ?? findBy(cached => cached.id === message.id)
            ?? findBy(cached => cached.text === message.text && cached.interactionMode === message.interactionMode);
    };

    const mergedServerMessages = serverMessages.map(message => {
        if (message.type !== 'assistant') {
            return message;
        }

        const cached = findCachedAssistant(message);
        if (!cached) {
            return message;
        }

        return {
            ...message,
            thinkingProcess: hasItems(message.thinkingProcess) ? message.thinkingProcess : cached.thinkingProcess,
            workflowTrace: hasItems(message.workflowTrace) ? message.workflowTrace : cached.workflowTrace,
        };
    });

    // A terminal stream can finish just before the canonical assistant projection is visible to
    // the messages query. Preserve the locally terminal assistant and its optimistic USER parent;
    // the next refetch replaces both through their stable ids/parent id.
    const serverUserIds = new Set(
        serverMessages.filter(message => message.type === 'user').map(message => message.id),
    );
    const serverAssistantParentIds = new Set(
        serverMessages
            .filter(message => message.type === 'assistant' && Boolean(message.parentId))
            .map(message => message.parentId),
    );
    const cachedUserIds = new Set(
        cachedMessages.filter(message => message.type === 'user').map(message => message.id),
    );
    const pendingTerminalAssistantProjections = cachedMessages.filter(message =>
        message.type === 'assistant'
        && message.isStreaming === false
        && Boolean(message.parentId)
        && (serverUserIds.has(message.parentId as string) || cachedUserIds.has(message.parentId as string))
        && !serverAssistantParentIds.has(message.parentId)
        && (message.runtimeStatus === 'CANCELLED' || Boolean(message.error))
    );
    const pendingParentIds = new Set(
        pendingTerminalAssistantProjections.map(message => message.parentId as string),
    );
    const pendingUserProjections = cachedMessages.filter(message =>
        message.type === 'user'
        && pendingParentIds.has(message.id)
        && !serverUserIds.has(message.id),
    );

    return [...mergedServerMessages, ...pendingUserProjections, ...pendingTerminalAssistantProjections]
        .sort((left, right) => new Date(left.createdAt).getTime() - new Date(right.createdAt).getTime());
};

export function useChatMessages(sessionId: string) {
    const queryClient = useQueryClient();
    const queryKey = ['messages', sessionId];

    const { data: messages = [], ...queryInfo } = useQuery<Message[]>({
        queryKey,
        queryFn: async () => {
            const cachedMessages = queryClient.getQueryData<Message[]>(queryKey) ?? [];
            const serverMessages = await api.fetchMessages(sessionId);
            const transformedMessages = serverMessages
                .map(transformMessageDtoToModel)
                .sort((a, b) => new Date(a.createdAt).getTime() - new Date(b.createdAt).getTime());
            return mergeTransientMessageState(transformedMessages, cachedMessages);
        },
        enabled: !!sessionId,
    });

    const updateMessageMutation = useMutation({
        mutationFn: api.updateMessage,
        onMutate: async ({ messageId, newContent }) => {
            await queryClient.cancelQueries({ queryKey });
            const previousMessages = queryClient.getQueryData<Message[]>(queryKey) ?? [];
            queryClient.setQueryData<Message[]>(queryKey, old =>
                old?.map(msg => msg.id === messageId ? { ...msg, text: newContent } : msg)
            );
            return { previousMessages };
        },
        onError: (err, variables, context) => {
            if (context?.previousMessages) {
                queryClient.setQueryData(queryKey, context.previousMessages);
            }
            toast.error('Не удалось обновить сообщение');
        },
        onSettled: () => {
            queryClient.invalidateQueries({ queryKey });
        },
    });

    const deleteMessageMutation = useMutation({
        mutationFn: api.deleteMessage,
        onMutate: async (messageId: string) => {
            await queryClient.cancelQueries({ queryKey });
            const previousMessages = queryClient.getQueryData<Message[]>(queryKey) ?? [];
            queryClient.setQueryData<Message[]>(queryKey, (old) =>
                old?.filter(msg => msg.id !== messageId && msg.parentId !== messageId)
            );
            return { previousMessages };
        },
        onError: (err, variables, context) => {
            if (context?.previousMessages) {
                queryClient.setQueryData(queryKey, context.previousMessages);
            }
            toast.error(`Не удалось удалить сообщение: ${err.message}`);
        },
        onSettled: () => {
            queryClient.invalidateQueries({ queryKey });
        },
    });

    return {
        messages,
        ...queryInfo,
        updateMessage: updateMessageMutation.mutate,
        deleteMessage: deleteMessageMutation.mutate,
    };
}
