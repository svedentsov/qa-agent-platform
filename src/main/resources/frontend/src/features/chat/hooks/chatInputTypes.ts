import type { PromptUsage } from '@/types';

export const CHAT_QUERY_LIMIT = 4096;

export type PromptInsertMode = 'insert' | 'replace' | 'send';
export type PromptQuickFilter = 'all' | 'popular' | 'recent' | 'category' | 'withoutVariables';

export interface PromptUsageDraft {
    promptId: string;
    promptName: string;
    variables: Record<string, unknown>;
    renderedContent: string;
    insertMode: PromptInsertMode;
}

export interface MentionCounts {
    agentMentions: number;
    knowledgeMentions: number;
}

export type SendDisabledReason = 'loading' | 'uploading' | 'overLimit' | 'empty' | 'incompleteAgentCommand' | null;

export type BuildPromptUsage = (
    promptId: string,
    promptName: string,
    variables: Record<string, unknown>,
    renderedContent: string,
    insertMode: PromptInsertMode,
) => PromptUsage;
