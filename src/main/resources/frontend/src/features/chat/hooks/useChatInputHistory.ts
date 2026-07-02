import { KeyboardEvent, RefObject, useCallback, useRef } from 'react';
import type { Dispatch, SetStateAction } from 'react';
import { getMentionCounts, getTrimmedEditorText, setEditorPlainText } from './chatInputEditorDom';
import type { MentionCounts, PromptUsageDraft } from './chatInputTypes';

interface UseChatInputHistoryProps {
    editorRef: RefObject<HTMLDivElement>;
    focusEditorEnd: () => void;
    setInputLength: (length: number) => void;
    setMentionCounts: (counts: MentionCounts) => void;
    setIsIncompleteAgentCommand: (value: boolean) => void;
    setUsedPromptDrafts: Dispatch<SetStateAction<PromptUsageDraft[]>>;
}

export const useChatInputHistory = ({
    editorRef,
    focusEditorEnd,
    setInputLength,
    setMentionCounts,
    setIsIncompleteAgentCommand,
    setUsedPromptDrafts,
}: UseChatInputHistoryProps) => {
    const messageHistoryRef = useRef<string[]>([]);
    const historyIndexRef = useRef<number | null>(null);

    const pushMessageHistory = useCallback((text: string) => {
        const entry = text.trim();
        if (!entry) return;

        const history = messageHistoryRef.current;
        if (history[history.length - 1] === entry) {
            historyIndexRef.current = null;
            return;
        }

        messageHistoryRef.current = [...history, entry].slice(-50);
        historyIndexRef.current = null;
    }, []);

    const resetHistoryNavigation = useCallback(() => {
        historyIndexRef.current = null;
    }, []);

    const setHistoryText = useCallback((text: string) => {
        const editor = editorRef.current;
        if (!editor) return;

        setEditorPlainText(editor, text);
        focusEditorEnd();
        const trimmedText = text.trim();
        setInputLength(trimmedText.length);
        const counts = getMentionCounts(editor);
        setMentionCounts(counts);
        setIsIncompleteAgentCommand(trimmedText === '/' && counts.agentMentions === 0);
        setUsedPromptDrafts([]);
    }, [editorRef, focusEditorEnd, setInputLength, setIsIncompleteAgentCommand, setMentionCounts, setUsedPromptDrafts]);

    const handleHistoryNavigation = useCallback((event: KeyboardEvent<HTMLDivElement>) => {
        if (
            (event.key !== 'ArrowUp' && event.key !== 'ArrowDown') ||
            event.shiftKey ||
            event.altKey ||
            event.ctrlKey ||
            event.metaKey
        ) {
            return false;
        }

        const editor = editorRef.current;
        const history = messageHistoryRef.current;
        if (!editor || history.length === 0) return false;

        const currentText = getTrimmedEditorText(editor);
        const currentIndex = historyIndexRef.current;
        if (currentIndex === null && currentText !== '') return false;

        event.preventDefault();

        if (event.key === 'ArrowUp') {
            const nextIndex = currentIndex === null
                ? history.length - 1
                : Math.max(0, currentIndex - 1);
            historyIndexRef.current = nextIndex;
            setHistoryText(history[nextIndex]);
            return true;
        }

        if (currentIndex === null) {
            const nextIndex = history.length - 1;
            historyIndexRef.current = nextIndex;
            setHistoryText(history[nextIndex]);
            return true;
        }

        const nextIndex = currentIndex + 1;
        if (nextIndex >= history.length) {
            historyIndexRef.current = null;
            setHistoryText('');
            return true;
        }

        historyIndexRef.current = nextIndex;
        setHistoryText(history[nextIndex]);
        return true;
    }, [editorRef, setHistoryText]);

    return {
        handleHistoryNavigation,
        pushMessageHistory,
        resetHistoryNavigation,
    };
};
