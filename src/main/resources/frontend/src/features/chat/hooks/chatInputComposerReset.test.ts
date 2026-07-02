import { describe, expect, it, vi } from 'vitest';
import type { RefObject } from 'react';
import { resetChatInputComposer } from './chatInputComposerReset';

describe('resetChatInputComposer', () => {
    it('clears editor content and resets submit-related composer state', () => {
        const editor = document.createElement('div');
        editor.innerHTML = '<span class="agent-lozenge">/agent</span> text';
        const editorRef = { current: editor } as RefObject<HTMLDivElement>;
        const setInputLength = vi.fn();
        const setIsIncompleteAgentCommand = vi.fn();
        const setMentionCounts = vi.fn();
        const setUsedPromptDrafts = vi.fn();

        resetChatInputComposer({
            editorRef,
            setInputLength,
            setIsIncompleteAgentCommand,
            setMentionCounts,
            setUsedPromptDrafts,
        });

        expect(editor.innerHTML).toBe('');
        expect(setInputLength).toHaveBeenCalledWith(0);
        expect(setIsIncompleteAgentCommand).toHaveBeenCalledWith(false);
        expect(setMentionCounts).toHaveBeenCalledWith({ agentMentions: 0, knowledgeMentions: 0 });
        expect(setUsedPromptDrafts).toHaveBeenCalledWith([]);
    });
});
