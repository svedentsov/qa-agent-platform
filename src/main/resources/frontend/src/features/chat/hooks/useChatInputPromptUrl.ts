import { MutableRefObject, RefObject, useCallback, useEffect } from 'react';
import { UserPrompt } from '@/features/prompts/types';
import { getMentionCounts } from './chatInputEditorDom';
import { getPromptVariables } from './chatInputPromptUtils';
import {
    MentionCounts,
    PromptInsertMode,
    PromptUsageDraft,
} from './chatInputTypes';

interface UseChatInputPromptUrlProps {
    prompts: UserPrompt[];
    search: string;
    navigate: (path: string) => void;
    editorRef: RefObject<HTMLDivElement>;
    appliedPromptIdRef: MutableRefObject<string | null>;
    promptInsertRangeRef: MutableRefObject<Range | null>;
    replaceEditorText: (text: string) => void;
    setPendingPrompt: (prompt: UserPrompt | null) => void;
    setPromptInsertMode: (mode: PromptInsertMode) => void;
    setUsedPromptDrafts: (drafts: PromptUsageDraft[]) => void;
    setInputLength: (length: number) => void;
    setMentionCounts: (counts: MentionCounts) => void;
}

export function useChatInputPromptUrl({
    prompts,
    search,
    navigate,
    editorRef,
    appliedPromptIdRef,
    promptInsertRangeRef,
    replaceEditorText,
    setPendingPrompt,
    setPromptInsertMode,
    setUsedPromptDrafts,
    setInputLength,
    setMentionCounts,
}: UseChatInputPromptUrlProps) {
    const clearPromptIdFromUrl = useCallback(() => {
        const params = new URLSearchParams(search);
        if (!params.has('promptId')) {
            return;
        }

        params.delete('promptId');
        const queryString = params.toString();
        if (typeof window !== 'undefined') {
            const url = new URL(window.location.href);
            url.search = queryString;
            window.history.replaceState(window.history.state, '', `${url.pathname}${url.search}${url.hash}`);
            return;
        }

        navigate(queryString ? `/chat?${queryString}` : '/chat');
    }, [navigate, search]);

    useEffect(() => {
        const promptId = new URLSearchParams(search).get('promptId');
        if (!promptId || prompts.length === 0 || appliedPromptIdRef.current === promptId) {
            return;
        }

        const prompt = prompts.find(item => item.id === promptId);
        if (!prompt) {
            return;
        }

        appliedPromptIdRef.current = promptId;
        setPromptInsertMode('replace');
        promptInsertRangeRef.current = null;

        const variables = getPromptVariables(prompt);
        if (variables.length > 0) {
            setPendingPrompt(prompt);
            clearPromptIdFromUrl();
            return;
        }

        replaceEditorText(prompt.content);
        setUsedPromptDrafts([{
            promptId: prompt.id,
            promptName: prompt.name,
            variables: {},
            renderedContent: prompt.content,
            insertMode: 'replace',
        }]);
        setInputLength(prompt.content.trim().length);
        setMentionCounts(getMentionCounts(editorRef.current));
        clearPromptIdFromUrl();
    }, [
        appliedPromptIdRef,
        clearPromptIdFromUrl,
        editorRef,
        promptInsertRangeRef,
        prompts,
        replaceEditorText,
        search,
        setInputLength,
        setMentionCounts,
        setPendingPrompt,
        setPromptInsertMode,
        setUsedPromptDrafts,
    ]);
}
