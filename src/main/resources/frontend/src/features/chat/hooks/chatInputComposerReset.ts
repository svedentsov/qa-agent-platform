import type { RefObject } from 'react';
import type { MentionCounts, PromptUsageDraft } from './chatInputTypes';

interface ResetChatInputComposerParams {
    editorRef: RefObject<HTMLDivElement>;
    setInputLength: (length: number) => void;
    setIsIncompleteAgentCommand: (value: boolean) => void;
    setMentionCounts: (counts: MentionCounts) => void;
    setUsedPromptDrafts: (drafts: PromptUsageDraft[]) => void;
}

export const EMPTY_MENTION_COUNTS: MentionCounts = {
    agentMentions: 0,
    knowledgeMentions: 0,
};

export const resetChatInputComposer = ({
    editorRef,
    setInputLength,
    setIsIncompleteAgentCommand,
    setMentionCounts,
    setUsedPromptDrafts,
}: ResetChatInputComposerParams) => {
    if (editorRef.current) {
        editorRef.current.innerHTML = '';
    }
    setInputLength(0);
    setIsIncompleteAgentCommand(false);
    setMentionCounts(EMPTY_MENTION_COUNTS);
    setUsedPromptDrafts([]);
};
