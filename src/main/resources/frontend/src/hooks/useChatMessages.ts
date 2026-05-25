import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { api } from '../api';
import { Message, ServerMessageDto } from '../types';
import toast from 'react-hot-toast';

const transformMessageDtoToModel = (dto: ServerMessageDto): Message => ({
  id: dto.id,
  taskId: dto.taskId,
  requestId: dto.requestId,
  parentId: dto.parentId ?? undefined,
  type: dto.role === 'USER' ? 'user' : 'assistant',
  text: dto.content,
  createdAt: dto.createdAt,
  sources: dto.sourceCitations,
  queryFormationHistory: dto.queryFormationHistory,
  finalPrompt: dto.finalPrompt,
  trustScoreReport: dto.trustScoreReport,
  validationReport: dto.validationReport,
  generationStats: dto.generationStats,
  attachments: dto.attachments,
  promptUsages: dto.promptUsages,
  isStreaming: false,
});

export function useChatMessages(sessionId: string) {
    const queryClient = useQueryClient();
    const queryKey = ['messages', sessionId];

    const { data: messages = [], ...queryInfo } = useQuery<Message[]>({
        queryKey,
        queryFn: async () => {
            const serverMessages = await api.fetchMessages(sessionId);
            return serverMessages
                .map(transformMessageDtoToModel)
                .sort((a, b) => new Date(a.createdAt).getTime() - new Date(b.createdAt).getTime());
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
