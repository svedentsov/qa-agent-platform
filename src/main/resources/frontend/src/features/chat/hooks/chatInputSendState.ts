import {
    CHAT_QUERY_LIMIT,
    MentionCounts,
    SendDisabledReason,
} from './chatInputTypes';

interface ChatInputSendStateInput {
    inputLength: number;
    isIncompleteAgentCommand: boolean;
    selectedFileCount: number;
    mentionCounts: MentionCounts;
    promptUsageCount: number;
    isLoading: boolean;
    isUploading: boolean;
}

export const getChatInputSendState = ({
    inputLength,
    isIncompleteAgentCommand,
    selectedFileCount,
    mentionCounts,
    promptUsageCount,
    isLoading,
    isUploading,
}: ChatInputSendStateInput): {
    isOverLimit: boolean;
    sendDisabledReason: SendDisabledReason;
} => {
    const isOverLimit = inputLength > CHAT_QUERY_LIMIT;
    const hasSendablePayload = (inputLength > 0 && !isIncompleteAgentCommand)
        || selectedFileCount > 0
        || mentionCounts.agentMentions > 0
        || mentionCounts.knowledgeMentions > 0
        || promptUsageCount > 0;
    const sendDisabledReason = isLoading
        ? 'loading'
        : isUploading
            ? 'uploading'
            : isOverLimit
                ? 'overLimit'
                : isIncompleteAgentCommand
                    ? 'incompleteAgentCommand'
                    : !hasSendablePayload
                        ? 'empty'
                        : null;

    return { isOverLimit, sendDisabledReason };
};
