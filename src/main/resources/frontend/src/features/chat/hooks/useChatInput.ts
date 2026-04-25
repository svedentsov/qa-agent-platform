import { useRef, KeyboardEvent, ClipboardEvent, useCallback, useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api } from '@/api';
import { AgentDefinition, KnowledgePage, PromptUsage } from '@/types';
import { UserPrompt, PromptVariable } from '@/features/prompts/types';
import * as promptApi from '@/features/prompts/api/promptApi';
import { useAutocompleteMenu } from './useAutocompleteMenu';

const CHAT_QUERY_LIMIT = 4096;
const VARIABLE_PATTERN = /\{\{([^}]+)}}/g;
export type PromptInsertMode = 'insert' | 'replace' | 'send';

interface UseChatInputProps {
    onSendMessage: (text: string, fileIds?: string[], knowledgePageIds?: string[], promptUsages?: PromptUsage[]) => void;
    onUpload: (file: File) => void;
    onClearSelection: () => void;
    selectedFileIds: Set<string>;
    isLoading: boolean;
    isUploading: boolean;
}

export interface PromptUsageDraft {
    promptId: string;
    promptName: string;
    variables: Record<string, unknown>;
    renderedContent: string;
    insertMode: PromptInsertMode;
}

interface MentionCounts {
    agentMentions: number;
    knowledgeMentions: number;
}

export type SendDisabledReason = 'loading' | 'uploading' | 'overLimit' | null;

const variablesFromContent = (content: string): PromptVariable[] => {
    const names = Array.from(content.matchAll(VARIABLE_PATTERN))
        .map(match => match[1]?.trim())
        .filter((name): name is string => Boolean(name))
        .filter((name, index, list) => list.indexOf(name) === index);

    return names.map(name => ({
        name,
        type: 'STRING',
        required: true,
    }));
};

const getPromptVariables = (prompt: UserPrompt): PromptVariable[] => {
    if (prompt.variables && prompt.variables.length > 0) {
        return prompt.variables;
    }
    return variablesFromContent(prompt.content);
};

const hashRenderedContent = (content: string): string => {
    let hash = 2166136261;
    for (let i = 0; i < content.length; i += 1) {
        hash ^= content.charCodeAt(i);
        hash = Math.imul(hash, 16777619);
    }
    return (hash >>> 0).toString(16).padStart(8, '0');
};

const getEditorText = (editor: HTMLElement): string => editor.innerText ?? editor.textContent ?? '';

const getTrimmedEditorText = (editor: HTMLElement): string => getEditorText(editor).trim();

const setEditorPlainText = (editor: HTMLElement, text: string) => {
    editor.innerText = text;
    if (editor.textContent !== text) {
        editor.textContent = text;
    }
};

const getMentionCounts = (editor: HTMLElement | null): MentionCounts => ({
    agentMentions: editor?.querySelectorAll('.agent-lozenge').length ?? 0,
    knowledgeMentions: editor?.querySelectorAll('.knowledge-lozenge').length ?? 0,
});

const findLastTriggerTextNode = (root: HTMLElement, triggerChar: string): { node: Text; index: number } | null => {
    const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
    let match: { node: Text; index: number } | null = null;
    let current = walker.nextNode();

    while (current) {
        const text = current.textContent || '';
        const index = text.lastIndexOf(triggerChar);
        if (index !== -1) {
            match = { node: current as Text, index };
        }
        current = walker.nextNode();
    }

    return match;
};

export const useChatInput = ({
    onSendMessage,
    onUpload,
    onClearSelection,
    selectedFileIds,
    isLoading,
    isUploading
}: UseChatInputProps) => {
    const editorRef = useRef<HTMLDivElement>(null);
    const fileInputRef = useRef<HTMLInputElement>(null);
    const promptInsertRangeRef = useRef<Range | null>(null);
    const messageHistoryRef = useRef<string[]>([]);
    const historyIndexRef = useRef<number | null>(null);
    const [pendingPrompt, setPendingPrompt] = useState<UserPrompt | null>(null);
    const [usedPromptDrafts, setUsedPromptDrafts] = useState<PromptUsageDraft[]>([]);
    const [promptInsertMode, setPromptInsertMode] = useState<PromptInsertMode>('insert');
    const [promptQuickFilter, setPromptQuickFilter] = useState<'all' | 'popular' | 'recent' | 'category' | 'withoutVariables'>('all');
    const [inputLength, setInputLength] = useState(0);
    const [mentionCounts, setMentionCounts] = useState<MentionCounts>({ agentMentions: 0, knowledgeMentions: 0 });

    const { data: agents = [] } = useQuery({
        queryKey: ['agents-list'],
        queryFn: api.getAgents
    });

    const { data: pages = [] } = useQuery({
        queryKey: ['knowledge-pages-list'],
        queryFn: api.getKnowledgePages
    });

    const { data: prompts = [] } = useQuery({
        queryKey: ['chat-prompts'],
        queryFn: () => promptApi.getAllPrompts()
    });

    const pendingPromptVariables = useMemo(
        () => pendingPrompt ? getPromptVariables(pendingPrompt) : [],
        [pendingPrompt]
    );

    const promptItems = useMemo(() => {
        const sorted = [...prompts];
        switch (promptQuickFilter) {
            case 'popular':
                return sorted.sort((a, b) => (b.usageCount ?? 0) - (a.usageCount ?? 0));
            case 'recent':
                return sorted.sort((a, b) => new Date(b.updatedAt || b.createdAt).getTime() - new Date(a.updatedAt || a.createdAt).getTime());
            case 'category':
                return sorted.filter(prompt => Boolean(prompt.categoryId || prompt.categoryName));
            case 'withoutVariables':
                return sorted.filter(prompt => getPromptVariables(prompt).length === 0);
            default:
                return sorted;
        }
    }, [promptQuickFilter, prompts]);

    const buildPromptUsage = useCallback((prompt: UserPrompt, renderedContent: string, variables: Record<string, unknown>, insertMode: PromptInsertMode): PromptUsage => ({
        promptId: prompt.id,
        promptName: prompt.name,
        variables,
        renderedContentHash: hashRenderedContent(renderedContent),
        insertMode,
    }), []);

    const focusEditorEnd = useCallback(() => {
        const editor = editorRef.current;
        if (!editor) return;

        editor.focus();
        const selection = window.getSelection();
        if (!selection) return;

        const range = document.createRange();
        range.selectNodeContents(editor);
        range.collapse(false);
        selection.removeAllRanges();
        selection.addRange(range);
    }, []);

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

    const setHistoryText = useCallback((text: string) => {
        const editor = editorRef.current;
        if (!editor) return;

        setEditorPlainText(editor, text);
        focusEditorEnd();
        setInputLength(text.trim().length);
        setMentionCounts(getMentionCounts(editor));
        setUsedPromptDrafts([]);
    }, [focusEditorEnd]);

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
    }, [setHistoryText]);

    const replaceCurrentTriggerWithText = useCallback((triggerChar: string, text: string) => {
        const editor = editorRef.current;
        const selection = window.getSelection();
        if (!editor || !selection || !selection.rangeCount) return;

        const range = selection.getRangeAt(0);
        const textNode = range.startContainer;

        if (textNode.nodeType === Node.TEXT_NODE) {
            const content = textNode.textContent || '';
            const lastTriggerIdx = content.lastIndexOf(triggerChar, range.startOffset - 1);

            if (lastTriggerIdx !== -1) {
                range.setStart(textNode, lastTriggerIdx);
                range.deleteContents();

                const renderedText = document.createTextNode(text);
                const spacer = document.createTextNode('\n');
                range.insertNode(renderedText);
                renderedText.after(spacer);

                const newRange = document.createRange();
                newRange.setStartAfter(spacer);
                newRange.collapse(true);
                selection.removeAllRanges();
                selection.addRange(newRange);
                editor.dispatchEvent(new InputEvent('input', { bubbles: true }));
                return;
            }
        }

        const triggerMatch = findLastTriggerTextNode(editor, triggerChar);
        if (triggerMatch) {
            const triggerRange = document.createRange();
            triggerRange.setStart(triggerMatch.node, triggerMatch.index);
            triggerRange.setEnd(triggerMatch.node, triggerMatch.node.textContent?.length ?? triggerMatch.index + 1);
            triggerRange.deleteContents();

            const renderedText = document.createTextNode(text);
            const spacer = document.createTextNode('\n');
            triggerRange.insertNode(renderedText);
            renderedText.after(spacer);

            const newRange = document.createRange();
            newRange.setStartAfter(spacer);
            newRange.collapse(true);
            selection.removeAllRanges();
            selection.addRange(newRange);
            editor.dispatchEvent(new InputEvent('input', { bubbles: true }));
            return;
        }

        focusEditorEnd();
        const appendSelection = window.getSelection();
        if (!appendSelection || !appendSelection.rangeCount) return;

        const appendRange = appendSelection.getRangeAt(0);
        const separator = editor.innerText.trim() ? '\n\n' : '';
        const appendedText = document.createTextNode(`${separator}${text}`);
        appendRange.insertNode(appendedText);
        appendRange.setStartAfter(appendedText);
        appendRange.collapse(true);
        appendSelection.removeAllRanges();
        appendSelection.addRange(appendRange);
        editor.dispatchEvent(new InputEvent('input', { bubbles: true }));
    }, [focusEditorEnd]);

    const replaceEditorText = useCallback((text: string) => {
        const editor = editorRef.current;
        if (!editor) return;

        setEditorPlainText(editor, text);
        focusEditorEnd();
        editor.dispatchEvent(new InputEvent('input', { bubbles: true }));
    }, [focusEditorEnd]);

    const sendRenderedPrompt = useCallback((prompt: UserPrompt, renderedContent: string, variables: Record<string, unknown>) => {
        const promptUsage = buildPromptUsage(prompt, renderedContent, variables, 'send');
        pushMessageHistory(renderedContent);
        onSendMessage(renderedContent, Array.from(selectedFileIds), [], [promptUsage]);
        editorRef.current && (editorRef.current.innerHTML = '');
        setInputLength(0);
        setMentionCounts({ agentMentions: 0, knowledgeMentions: 0 });
        setUsedPromptDrafts([]);
        setPendingPrompt(null);
        onClearSelection();
    }, [buildPromptUsage, onClearSelection, onSendMessage, pushMessageHistory, selectedFileIds]);

    const insertPromptText = useCallback((prompt: UserPrompt, renderedContent: string, variables: Record<string, unknown>) => {
        if (promptInsertMode === 'send') {
            sendRenderedPrompt(prompt, renderedContent, variables);
            return;
        }

        const selection = window.getSelection();
        if (selection && promptInsertRangeRef.current) {
            selection.removeAllRanges();
            selection.addRange(promptInsertRangeRef.current);
            promptInsertRangeRef.current = null;
        }

        if (promptInsertMode === 'replace') {
            replaceEditorText(renderedContent);
        } else {
            replaceCurrentTriggerWithText('#', renderedContent);
        }

        setUsedPromptDrafts(prev => [
            ...(promptInsertMode === 'replace' ? [] : prev),
            {
                promptId: prompt.id,
                promptName: prompt.name,
                variables,
                renderedContent,
                insertMode: promptInsertMode,
            },
        ]);
    }, [promptInsertMode, replaceCurrentTriggerWithText, replaceEditorText, sendRenderedPrompt]);

    const handlePromptSelected = useCallback((prompt: UserPrompt) => {
        const selection = window.getSelection();
        if (selection?.rangeCount) {
            promptInsertRangeRef.current = selection.getRangeAt(0).cloneRange();
        }

        const variables = getPromptVariables(prompt);
        if (variables.length > 0) {
            setPendingPrompt(prompt);
            return;
        }
        insertPromptText(prompt, prompt.content, {});
    }, [insertPromptText]);

    const agentMenu = useAutocompleteMenu<AgentDefinition>({
        triggerChar: '/',
        items: agents,
        editorRef,
        filterFn: (agent, query) => agent.name.toLowerCase().includes(query.toLowerCase()),
        onSelect: (agent) => {
            agentMenu.insertElement(() => {
                const span = document.createElement('span');
                span.className = 'agent-lozenge';
                span.textContent = `/${agent.name}`;
                span.contentEditable = 'false';
                span.dataset.agent = agent.name;
                return span;
            });
        }
    });

    const knowledgeMenu = useAutocompleteMenu<KnowledgePage>({
        triggerChar: '@',
        items: pages,
        editorRef,
        filterFn: (page, query) => page.title.toLowerCase().includes(query.toLowerCase()),
        onSelect: (page) => {
            knowledgeMenu.insertElement(() => {
                const span = document.createElement('span');
                span.className = 'knowledge-lozenge';
                span.textContent = `@${page.title}`;
                span.contentEditable = 'false';
                span.dataset.pageId = page.id;
                return span;
            });
        }
    });

    const promptMenu = useAutocompleteMenu<UserPrompt>({
        triggerChar: '#',
        items: promptItems,
        editorRef,
        filterFn: (prompt, query) => {
            const normalizedQuery = query.toLowerCase();
            return [
                prompt.name,
                prompt.description,
                prompt.categoryName,
                prompt.content,
            ].some(value => value?.toLowerCase().includes(normalizedQuery));
        },
        onSelect: handlePromptSelected
    });

    const handleInput = useCallback(() => {
        historyIndexRef.current = null;
        const editor = editorRef.current;
        if (editor && getTrimmedEditorText(editor) === '') {
            editor.innerHTML = '';
        }
        setInputLength(editor ? getTrimmedEditorText(editor).length : 0);
        setMentionCounts(getMentionCounts(editor));

        agentMenu.handleInput();
        knowledgeMenu.handleInput();
        promptMenu.handleInput();
    }, [agentMenu, knowledgeMenu, promptMenu]);

    const insertPlainTextAtSelection = useCallback((text: string) => {
        const editor = editorRef.current;
        if (!editor || !text) return;

        editor.focus();
        const selection = window.getSelection();
        const range = selection?.rangeCount ? selection.getRangeAt(0) : null;

        if (selection && range && editor.contains(range.commonAncestorContainer)) {
            range.deleteContents();
            const textNode = document.createTextNode(text);
            range.insertNode(textNode);
            range.setStartAfter(textNode);
            range.collapse(true);
            selection.removeAllRanges();
            selection.addRange(range);
        } else {
            editor.appendChild(document.createTextNode(text));
            focusEditorEnd();
        }

        setInputLength(getTrimmedEditorText(editor).length);
        setMentionCounts(getMentionCounts(editor));
        editor.dispatchEvent(new InputEvent('input', { bubbles: true }));
    }, [focusEditorEnd]);

    const handlePaste = useCallback((event: ClipboardEvent<HTMLDivElement>) => {
        if (isLoading || isUploading) return;

        const clipboard = event.clipboardData;
        const files = Array.from(clipboard.files || []);
        if (files.length > 0) {
            event.preventDefault();
            files.forEach(file => onUpload(file));
            return;
        }

        const plainText = clipboard.getData('text/plain');
        if (plainText) {
            event.preventDefault();
            insertPlainTextAtSelection(plainText);
        }
    }, [insertPlainTextAtSelection, isLoading, isUploading, onUpload]);

    const renderPendingPrompt = useCallback(async (variables: Record<string, unknown>) => {
        if (!pendingPrompt) return;

        try {
            const renderedContent = await promptApi.renderPrompt(pendingPrompt.id, variables);
            insertPromptText(pendingPrompt, renderedContent, variables);
            setPendingPrompt(null);
        } catch (error) {
            toast.error((error as Error).message || 'Не удалось подготовить промпт');
        }
    }, [insertPromptText, pendingPrompt]);

    const closePromptDialog = useCallback(() => {
        setPendingPrompt(null);
        promptInsertRangeRef.current = null;
        focusEditorEnd();
    }, [focusEditorEnd]);

    const submitMessage = () => {
        const editor = editorRef.current;
        if (!editor || isLoading) return;

        const text = getTrimmedEditorText(editor);
        const pageIds: string[] = [];

        editor.querySelectorAll('.knowledge-lozenge').forEach(el => {
            const id = (el as HTMLElement).dataset.pageId;
            if (id) pageIds.push(id);
        });

        if (!text && selectedFileIds.size === 0 && pageIds.length === 0) return;
        if (text.length > CHAT_QUERY_LIMIT) {
            toast.error(`Сообщение длиннее ${CHAT_QUERY_LIMIT} символов. Сократите промпт перед отправкой.`);
            return;
        }

        const promptUsages: PromptUsage[] = usedPromptDrafts.map(prompt => ({
            promptId: prompt.promptId,
            promptName: prompt.promptName,
            variables: prompt.variables,
            renderedContentHash: hashRenderedContent(prompt.renderedContent),
            insertMode: prompt.insertMode,
        }));

        onSendMessage(text, Array.from(selectedFileIds), pageIds, promptUsages);
        pushMessageHistory(text);

        editor.innerHTML = '';
        setInputLength(0);
        setMentionCounts({ agentMentions: 0, knowledgeMentions: 0 });
        setUsedPromptDrafts([]);
        onClearSelection();
    };

    const handleKeyDown = (e: KeyboardEvent<HTMLDivElement>) => {
        if (agentMenu.handleKeyDown(e)) return;
        if (knowledgeMenu.handleKeyDown(e)) return;
        if (promptMenu.handleKeyDown(e)) return;
        if (handleHistoryNavigation(e)) return;

        if (e.key === 'Enter' && !e.shiftKey) {
            e.preventDefault();
            submitMessage();
        }
    };

    const openPromptMenu = () => {
        const editor = editorRef.current;
        if (!editor || isLoading) return;

        focusEditorEnd();
        const selection = window.getSelection();
        if (!selection || !selection.rangeCount) return;

        const range = selection.getRangeAt(0);
        const textNode = document.createTextNode('#');
        range.insertNode(textNode);
        range.setStart(textNode, 1);
        range.collapse(true);
        selection.removeAllRanges();
        selection.addRange(range);
        editor.dispatchEvent(new InputEvent('input', { bubbles: true }));
    };

    const toggleKnowledgeMenu = () => {
        // Existing hook extension point for a future programmatic knowledge picker.
    };

    const selectAgent = (agent: AgentDefinition) => {
        agentMenu.insertElement(() => {
            const span = document.createElement('span');
            span.className = 'agent-lozenge';
            span.textContent = `/${agent.name}`;
            span.contentEditable = 'false';
            span.dataset.agent = agent.name;
            return span;
        });
    };

    const selectPage = (page: KnowledgePage) => {
        knowledgeMenu.insertElement(() => {
            const span = document.createElement('span');
            span.className = 'knowledge-lozenge';
            span.textContent = `@${page.title}`;
            span.contentEditable = 'false';
            span.dataset.pageId = page.id;
            return span;
        });
    };

    const isOverLimit = inputLength > CHAT_QUERY_LIMIT;
    const sendDisabledReason: SendDisabledReason = isLoading
        ? 'loading'
        : isUploading
            ? 'uploading'
            : isOverLimit
                ? 'overLimit'
                : null;

    return {
        editorRef,
        fileInputRef,
        inputLength,
        agentMentionCount: mentionCounts.agentMentions,
        knowledgeMentionCount: mentionCounts.knowledgeMentions,
        promptUsageCount: usedPromptDrafts.length,
        queryLimit: CHAT_QUERY_LIMIT,
        isOverLimit,
        isUploading,
        isStreaming: isLoading,
        sendDisabledReason,
        isSendDisabled: sendDisabledReason !== null,
        handleAttachClick: () => fileInputRef.current?.click(),
        handleInput,
        handlePaste,
        handleKeyDown,
        submitMessage,
        openPromptMenu,
        closePromptDialog,
        renderPendingPrompt,
        promptDialog: {
            prompt: pendingPrompt,
            variables: pendingPromptVariables,
        },
        toggleKnowledgeMenu,
        mentionState: {
            isOpen: agentMenu.isOpen,
            filteredAgents: agentMenu.items,
            activeIndex: agentMenu.activeIndex,
            selectAgent
        },
        knowledgeState: {
            isOpen: knowledgeMenu.isOpen,
            filteredPages: knowledgeMenu.items,
            activeIndex: knowledgeMenu.activeIndex,
            selectPage
        },
        promptState: {
            isOpen: promptMenu.isActive,
            filteredPrompts: promptMenu.items,
            activeIndex: promptMenu.activeIndex,
            selectPrompt: handlePromptSelected,
            quickFilter: promptQuickFilter,
            setQuickFilter: setPromptQuickFilter,
            insertMode: promptInsertMode,
            setInsertMode: setPromptInsertMode
        }
    };
};
