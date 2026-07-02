import { RefObject, useCallback } from 'react';
import toast from 'react-hot-toast';
import { AgentDefinition, ChatAgentMention, ChatInteractionMode, PromptUsage } from '@/types';
import {
    getAgentMentions,
    getTrimmedEditorTextWithoutKnowledgeMentions,
    normalizeTextWithAgentMentions,
} from './chatInputEditorDom';
import { hashRenderedContent } from './chatInputPromptUtils';
import {
    CHAT_QUERY_LIMIT,
    PromptUsageDraft,
} from './chatInputTypes';

interface UseChatInputSubmitProps {
    editorRef: RefObject<HTMLDivElement>;
    agents: AgentDefinition[];
    selectedFileIds: Set<string>;
    usedPromptDrafts: PromptUsageDraft[];
    selectedModelName?: string;
    interactionMode: ChatInteractionMode;
    isLoading: boolean;
    onSendMessage: (
        text: string,
        fileIds?: string[],
        knowledgePageIds?: string[],
        promptUsages?: PromptUsage[],
        modelName?: string,
        interactionMode?: ChatInteractionMode,
        agentMentions?: ChatAgentMention[]
    ) => void;
    pushMessageHistory: (message: string) => void;
    resetComposer: () => void;
}

const collectKnowledgePageIds = (editor: HTMLDivElement) => {
    const pageIds: string[] = [];
    editor.querySelectorAll('.knowledge-lozenge').forEach(el => {
        const id = (el as HTMLElement).dataset.pageId;
        if (id) pageIds.push(id);
    });
    return pageIds;
};

const promptUsagesFromDrafts = (drafts: PromptUsageDraft[]): PromptUsage[] => drafts.map(prompt => ({
    promptId: prompt.promptId,
    promptName: prompt.promptName,
    variables: prompt.variables,
    renderedContentHash: hashRenderedContent(prompt.renderedContent),
    insertMode: prompt.insertMode,
}));

export function useChatInputSubmit({
    editorRef,
    agents,
    selectedFileIds,
    usedPromptDrafts,
    selectedModelName,
    interactionMode,
    isLoading,
    onSendMessage,
    pushMessageHistory,
    resetComposer,
}: UseChatInputSubmitProps) {
    return useCallback(() => {
        const editor = editorRef.current;
        if (!editor || isLoading) return;

        const text = normalizeTextWithAgentMentions(editor, getTrimmedEditorTextWithoutKnowledgeMentions(editor));
        const pageIds = collectKnowledgePageIds(editor);
        const agentMentions = getAgentMentions(editor, agents);

        if (!text && selectedFileIds.size === 0 && pageIds.length === 0) return;
        if (text === '/' && selectedFileIds.size === 0 && pageIds.length === 0 && agentMentions.length === 0) return;
        if (text.length > CHAT_QUERY_LIMIT) {
            toast.error(`Сообщение длиннее ${CHAT_QUERY_LIMIT} символов. Сократите промпт перед отправкой.`);
            return;
        }

        const fileIds = selectedFileIds.size > 0 ? Array.from(selectedFileIds) : undefined;
        const knowledgePageIds = pageIds.length > 0 ? pageIds : undefined;

        onSendMessage(
            text,
            fileIds,
            knowledgePageIds,
            promptUsagesFromDrafts(usedPromptDrafts),
            selectedModelName || undefined,
            interactionMode,
            agentMentions
        );
        pushMessageHistory(text);
        resetComposer();
    }, [
        agents,
        editorRef,
        interactionMode,
        isLoading,
        onSendMessage,
        pushMessageHistory,
        resetComposer,
        selectedFileIds,
        selectedModelName,
        usedPromptDrafts,
    ]);
}
