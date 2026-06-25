import { useRef, KeyboardEvent, ClipboardEvent, useCallback, useEffect, useMemo, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api } from '@/api';
import { AgentDefinition, ChatAgentMention, KnowledgePage, PromptUsage, ChatInteractionMode } from '@/types';
import {
    CUSTOM_AGENTS_CHANGED_EVENT,
    customAgentToDefinition,
    isCustomAgentDefinition,
    readCustomAgents,
} from '@/features/agents/customAgents';
import { UserPrompt, PromptVariable } from '@/features/prompts/types';
import * as promptApi from '@/features/prompts/api/promptApi';
import { useAutocompleteMenu } from './useAutocompleteMenu';
import { useRouter } from '@/hooks/useRouter';

const CHAT_QUERY_LIMIT = 4096;
const VARIABLE_PATTERN = /\{\{([^}]+)}}/g;
export type PromptInsertMode = 'insert' | 'replace' | 'send';
export type PromptQuickFilter = 'all' | 'popular' | 'recent' | 'category' | 'withoutVariables';

interface UseChatInputProps {
    onSendMessage: (text: string, fileIds?: string[], knowledgePageIds?: string[], promptUsages?: PromptUsage[], modelName?: string, interactionMode?: ChatInteractionMode, agentMentions?: ChatAgentMention[]) => void;
    onUpload: (file: File) => void;
    onClearSelection: () => void;
    selectedFileIds: Set<string>;
    isLoading: boolean;
    isUploading: boolean;
    selectedModelName?: string;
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

export type SendDisabledReason = 'loading' | 'uploading' | 'overLimit' | 'empty' | 'incompleteAgentCommand' | null;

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

const escapeRegExp = (value: string): string => value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');

const normalizeTextWithAgentMentions = (editor: HTMLElement, text: string): string => {
    const registryAgentNames = Array.from(editor.querySelectorAll('.agent-lozenge'))
        .map(element => element as HTMLElement)
        .filter(element => !element.dataset.customAgentId)
        .map(element => element.dataset.agent)
        .filter((name): name is string => Boolean(name));

    if (registryAgentNames.length === 0) {
        return text;
    }

    const agentCommand = `/${registryAgentNames[0]}`;
    const normalizedText = text.replace(/\u00a0/g, ' ');
    const commandPattern = new RegExp(`${escapeRegExp(agentCommand)}(?=\\s|$)`, 'g');
    const message = normalizedText
        .replace(commandPattern, '')
        .replace(/[ \t]{2,}/g, ' ')
        .replace(/\n{3,}/g, '\n\n')
        .trim();

    return message ? `${agentCommand} ${message}` : agentCommand;
};

const toChatAgentMention = (agent: AgentDefinition): ChatAgentMention | null => {
    if (!isCustomAgentDefinition(agent)) {
        return null;
    }

    return {
        id: agent.customAgentId,
        name: agent.name,
        description: agent.description,
        prompt: agent.prompt,
        modelName: agent.modelName,
        skillIds: agent.skillIds ?? [],
        custom: true,
    };
};

const getAgentMentions = (editor: HTMLElement | null, agents: AgentDefinition[]): ChatAgentMention[] => {
    if (!editor) {
        return [];
    }

    const byCustomId = new Map<string, AgentDefinition>();
    const byName = new Map<string, AgentDefinition>();
    agents.forEach((agent) => {
        if (isCustomAgentDefinition(agent)) {
            byCustomId.set(agent.customAgentId, agent);
        }
        byName.set(agent.name, agent);
    });

    return Array.from(editor.querySelectorAll('.agent-lozenge'))
        .map((element) => {
            const htmlElement = element as HTMLElement;
            const agent = htmlElement.dataset.customAgentId
                ? byCustomId.get(htmlElement.dataset.customAgentId)
                : byName.get(htmlElement.dataset.agent || '');
            return agent ? toChatAgentMention(agent) : null;
        })
        .filter((mention): mention is ChatAgentMention => Boolean(mention))
        .filter((mention, index, mentions) => mentions.findIndex((item) => item.id === mention.id) === index);
};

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
    isUploading,
    selectedModelName
}: UseChatInputProps) => {
    const queryClient = useQueryClient();
    const { search, navigate } = useRouter();
    const editorRef = useRef<HTMLDivElement>(null);
    const fileInputRef = useRef<HTMLInputElement>(null);
    const promptInsertRangeRef = useRef<Range | null>(null);
    const programmaticPromptTriggerRef = useRef<Text | null>(null);
    const programmaticAutocompleteTriggerRef = useRef<{ node: Text; triggerChar: '/' | '@' } | null>(null);
    const appliedPromptIdRef = useRef<string | null>(null);
    const messageHistoryRef = useRef<string[]>([]);
    const historyIndexRef = useRef<number | null>(null);
    const [pendingPrompt, setPendingPrompt] = useState<UserPrompt | null>(null);
    const [usedPromptDrafts, setUsedPromptDrafts] = useState<PromptUsageDraft[]>([]);
    const [promptInsertMode, setPromptInsertMode] = useState<PromptInsertMode>('insert');
    const [promptQuickFilter, setPromptQuickFilter] = useState<PromptQuickFilter>('all');
    const [isPromptPickerOpen, setIsPromptPickerOpen] = useState(false);
    const [promptPickerSearch, setPromptPickerSearch] = useState('');
    const [inputLength, setInputLength] = useState(0);
    const [isIncompleteAgentCommand, setIsIncompleteAgentCommand] = useState(false);
    const [mentionCounts, setMentionCounts] = useState<MentionCounts>({ agentMentions: 0, knowledgeMentions: 0 });
    const [interactionMode, setInteractionMode] = useState<ChatInteractionMode>('CHAT');
    const [customAgents, setCustomAgents] = useState(() => readCustomAgents());

    const { data: registryAgents = [] } = useQuery({
        queryKey: ['agents-list'],
        queryFn: () => api.getAgents()
    });

    const { data: pages = [] } = useQuery({
        queryKey: ['knowledge-pages-list'],
        queryFn: () => api.getKnowledgePages()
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

    const promptPickerItems = useMemo(() => {
        const normalizedSearch = promptPickerSearch.trim().toLowerCase();
        if (!normalizedSearch) {
            return promptItems;
        }

        return promptItems.filter(prompt => [
            prompt.name,
            prompt.description,
            prompt.categoryName,
            prompt.content,
        ].some(value => value?.toLowerCase().includes(normalizedSearch)));
    }, [promptItems, promptPickerSearch]);

    const agents = useMemo<AgentDefinition[]>(() => {
        const customDefinitions = customAgents.map(customAgentToDefinition);
        const customNames = new Set(customDefinitions.map((agent) => agent.name));
        return [
            ...customDefinitions,
            ...registryAgents.filter((agent) => !customNames.has(agent.name)),
        ];
    }, [customAgents, registryAgents]);

    useEffect(() => {
        const refreshCustomAgents = () => setCustomAgents(readCustomAgents());

        window.addEventListener(CUSTOM_AGENTS_CHANGED_EVENT, refreshCustomAgents);
        window.addEventListener('storage', refreshCustomAgents);
        return () => {
            window.removeEventListener(CUSTOM_AGENTS_CHANGED_EVENT, refreshCustomAgents);
            window.removeEventListener('storage', refreshCustomAgents);
        };
    }, []);

    const buildPromptUsage = useCallback((prompt: UserPrompt, renderedContent: string, variables: Record<string, unknown>, insertMode: PromptInsertMode): PromptUsage => ({
        promptId: prompt.id,
        promptName: prompt.name,
        variables,
        renderedContentHash: hashRenderedContent(renderedContent),
        insertMode,
    }), []);

    const incrementPromptUsage = useCallback((promptId: string) => {
        void promptApi.incrementUsage(promptId)
            .then(() => {
                void queryClient.invalidateQueries({ queryKey: ['chat-prompts'] });
            })
            .catch((error) => {
                console.warn('Failed to increment prompt usage:', error);
            });
    }, [queryClient]);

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

    const clearProgrammaticPromptTrigger = useCallback(() => {
        const editor = editorRef.current;
        const triggerNode = programmaticPromptTriggerRef.current;

        if (triggerNode?.parentNode) {
            triggerNode.parentNode.removeChild(triggerNode);
            editor?.dispatchEvent(new InputEvent('input', { bubbles: true }));
        }

        programmaticPromptTriggerRef.current = null;
        promptInsertRangeRef.current = null;
        focusEditorEnd();
    }, [focusEditorEnd]);

    const clearProgrammaticAutocompleteTrigger = useCallback((triggerChar?: '/' | '@') => {
        const editor = editorRef.current;
        const trigger = programmaticAutocompleteTriggerRef.current;

        if (!trigger || (triggerChar && trigger.triggerChar !== triggerChar)) {
            return;
        }

        if (trigger.node.parentNode) {
            trigger.node.parentNode.removeChild(trigger.node);
            editor?.dispatchEvent(new InputEvent('input', { bubbles: true }));
        }

        programmaticAutocompleteTriggerRef.current = null;
        focusEditorEnd();
    }, [focusEditorEnd]);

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
        const trimmedText = text.trim();
        setInputLength(trimmedText.length);
        const counts = getMentionCounts(editor);
        setMentionCounts(counts);
        setIsIncompleteAgentCommand(trimmedText === '/' && counts.agentMentions === 0);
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
        const separator = getTrimmedEditorText(editor) ? '\n\n' : '';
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

    const insertAutocompleteTrigger = useCallback((triggerChar: '/' | '@') => {
        const editor = editorRef.current;
        if (!editor || isLoading) return;

        editor.focus();
        const selection = window.getSelection();
        const range = document.createRange();
        const currentRange = selection?.rangeCount ? selection.getRangeAt(0) : null;

        if (currentRange && editor.contains(currentRange.commonAncestorContainer)) {
            range.setStart(currentRange.startContainer, currentRange.startOffset);
            range.setEnd(currentRange.endContainer, currentRange.endOffset);
        } else {
            range.selectNodeContents(editor);
            range.collapse(false);
        }

        const currentText = getEditorText(editor);
        const needsSeparator = currentText.length > 0 && !/\s$/.test(currentText);
        const triggerText = `${needsSeparator ? ' ' : ''}${triggerChar}`;
        const triggerNode = document.createTextNode(triggerText);

        range.deleteContents();
        range.insertNode(triggerNode);
        programmaticAutocompleteTriggerRef.current = { node: triggerNode, triggerChar };

        const nextRange = document.createRange();
        nextRange.setStart(triggerNode, triggerText.length);
        nextRange.collapse(true);
        selection?.removeAllRanges();
        selection?.addRange(nextRange);
        editor.dispatchEvent(new InputEvent('input', { bubbles: true }));
    }, [isLoading]);

    const sendRenderedPrompt = useCallback((prompt: UserPrompt, renderedContent: string, variables: Record<string, unknown>) => {
        const promptUsage = buildPromptUsage(prompt, renderedContent, variables, 'send');
        incrementPromptUsage(prompt.id);
        pushMessageHistory(renderedContent);
        onSendMessage(renderedContent, Array.from(selectedFileIds), [], [promptUsage], selectedModelName || undefined, interactionMode);
        editorRef.current && (editorRef.current.innerHTML = '');
        setInputLength(0);
        setIsIncompleteAgentCommand(false);
        setMentionCounts({ agentMentions: 0, knowledgeMentions: 0 });
        setUsedPromptDrafts([]);
        setPendingPrompt(null);
        programmaticPromptTriggerRef.current = null;
        promptInsertRangeRef.current = null;
        onClearSelection();
    }, [buildPromptUsage, incrementPromptUsage, interactionMode, onClearSelection, onSendMessage, pushMessageHistory, selectedFileIds, selectedModelName]);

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
        programmaticPromptTriggerRef.current = null;

        if (promptInsertMode === 'replace') {
            replaceEditorText(renderedContent);
        } else {
            replaceCurrentTriggerWithText('#', renderedContent);
        }

        incrementPromptUsage(prompt.id);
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
    }, [incrementPromptUsage, promptInsertMode, replaceCurrentTriggerWithText, replaceEditorText, sendRenderedPrompt]);

    const handlePromptSelected = useCallback((prompt: UserPrompt) => {
        const selection = window.getSelection();
        const editor = editorRef.current;
        if (selection?.rangeCount && editor) {
            const range = selection.getRangeAt(0);
            if (editor.contains(range.commonAncestorContainer)) {
                promptInsertRangeRef.current = range.cloneRange();
            }
        }

        const variables = getPromptVariables(prompt);
        if (variables.length > 0) {
            setPendingPrompt(prompt);
            return;
        }
        insertPromptText(prompt, prompt.content, {});
    }, [insertPromptText]);

    const clearPromptIdFromUrl = useCallback(() => {
        const params = new URLSearchParams(search);
        if (!params.has('promptId')) {
            return;
        }

        params.delete('promptId');
        const queryString = params.toString();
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
        incrementPromptUsage(prompt.id);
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
    }, [clearPromptIdFromUrl, incrementPromptUsage, prompts, replaceEditorText, search]);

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
                if (isCustomAgentDefinition(agent)) {
                    span.dataset.customAgentId = agent.customAgentId;
                }
                return span;
            });
            programmaticAutocompleteTriggerRef.current = null;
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
            programmaticAutocompleteTriggerRef.current = null;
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

    useEffect(() => {
        if (!promptMenu.isActive) return;

        setPromptInsertMode('insert');
        setPromptQuickFilter('all');
    }, [promptMenu.isActive]);

    const hidePromptPicker = useCallback(() => {
        setIsPromptPickerOpen(false);
        setPromptPickerSearch('');
        promptMenu.close();
    }, [promptMenu]);

    const closePromptPicker = useCallback(() => {
        hidePromptPicker();
        clearProgrammaticPromptTrigger();
    }, [clearProgrammaticPromptTrigger, hidePromptPicker]);

    const selectPromptFromPicker = useCallback((prompt: UserPrompt) => {
        hidePromptPicker();
        handlePromptSelected(prompt);
    }, [handlePromptSelected, hidePromptPicker]);

    const handleInput = useCallback(() => {
        historyIndexRef.current = null;
        const editor = editorRef.current;
        const trimmedText = editor ? getTrimmedEditorText(editor) : '';
        if (editor && trimmedText === '') {
            editor.innerHTML = '';
            setUsedPromptDrafts([]);
        }
        setInputLength(trimmedText.length);
        const counts = getMentionCounts(editor);
        setMentionCounts(counts);
        setIsIncompleteAgentCommand(trimmedText === '/' && counts.agentMentions === 0);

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

        const trimmedText = getTrimmedEditorText(editor);
        const counts = getMentionCounts(editor);
        setInputLength(trimmedText.length);
        setMentionCounts(counts);
        setIsIncompleteAgentCommand(trimmedText === '/' && counts.agentMentions === 0);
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
        closePromptPicker();
    }, [closePromptPicker]);

    const closeOpenTransientLayer = useCallback(() => {
        let handled = false;

        if (isPromptPickerOpen) {
            closePromptPicker();
            handled = true;
        }

        if (promptMenu.isActive) {
            promptMenu.close();
            clearProgrammaticPromptTrigger();
            handled = true;
        }

        if (agentMenu.isActive) {
            agentMenu.close();
            clearProgrammaticAutocompleteTrigger('/');
            handled = true;
        }

        if (knowledgeMenu.isActive) {
            knowledgeMenu.close();
            clearProgrammaticAutocompleteTrigger('@');
            handled = true;
        }

        return handled;
    }, [
        agentMenu,
        clearProgrammaticAutocompleteTrigger,
        clearProgrammaticPromptTrigger,
        closePromptPicker,
        isPromptPickerOpen,
        knowledgeMenu,
        promptMenu,
    ]);

    useEffect(() => {
        if (!isPromptPickerOpen && !promptMenu.isActive && !agentMenu.isActive && !knowledgeMenu.isActive) {
            return undefined;
        }

        const handleDocumentKeyDown = (event: globalThis.KeyboardEvent) => {
            if (event.key !== 'Escape') {
                return;
            }

            if (closeOpenTransientLayer()) {
                event.preventDefault();
                event.stopPropagation();
            }
        };

        document.addEventListener('keydown', handleDocumentKeyDown);
        return () => document.removeEventListener('keydown', handleDocumentKeyDown);
    }, [
        agentMenu.isActive,
        closeOpenTransientLayer,
        isPromptPickerOpen,
        knowledgeMenu.isActive,
        promptMenu.isActive,
    ]);

    const submitMessage = () => {
        const editor = editorRef.current;
        if (!editor || isLoading) return;

        const text = normalizeTextWithAgentMentions(editor, getTrimmedEditorText(editor));
        const pageIds: string[] = [];

        editor.querySelectorAll('.knowledge-lozenge').forEach(el => {
            const id = (el as HTMLElement).dataset.pageId;
            if (id) pageIds.push(id);
        });

        const agentMentions = getAgentMentions(editor, agents);

        if (!text && selectedFileIds.size === 0 && pageIds.length === 0) return;
        if (text === '/' && selectedFileIds.size === 0 && pageIds.length === 0 && agentMentions.length === 0) return;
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

        onSendMessage(text, Array.from(selectedFileIds), pageIds, promptUsages, selectedModelName || undefined, interactionMode, agentMentions);
        pushMessageHistory(text);

        editor.innerHTML = '';
        setInputLength(0);
        setIsIncompleteAgentCommand(false);
        setMentionCounts({ agentMentions: 0, knowledgeMentions: 0 });
        setUsedPromptDrafts([]);
        onClearSelection();
    };

    const handleKeyDown = (e: KeyboardEvent<HTMLDivElement>) => {
        if (e.key === 'Escape' && closeOpenTransientLayer()) {
            e.preventDefault();
            return;
        }

        if (agentMenu.handleKeyDown(e)) return;
        if (knowledgeMenu.handleKeyDown(e)) return;
        if (isPromptPickerOpen && e.key === 'Escape') {
            e.preventDefault();
            closePromptPicker();
            return;
        }
        if (promptMenu.isActive && e.key === 'Escape') {
            if (promptMenu.handleKeyDown(e)) {
                clearProgrammaticPromptTrigger();
                return;
            }
        }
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

        if (isPromptPickerOpen || promptMenu.isActive) {
            closePromptPicker();
            return;
        }

        focusEditorEnd();
        setPromptInsertMode('insert');
        setPromptQuickFilter('all');
        const selection = window.getSelection();
        if (selection?.rangeCount) {
            promptInsertRangeRef.current = selection.getRangeAt(0).cloneRange();
        } else {
            const range = document.createRange();
            range.selectNodeContents(editor);
            range.collapse(false);
            selection?.removeAllRanges();
            selection?.addRange(range);
            promptInsertRangeRef.current = range.cloneRange();
        }
        setIsPromptPickerOpen(true);
    };

    const openAgentMenu = () => insertAutocompleteTrigger('/');

    const openKnowledgeMenu = () => insertAutocompleteTrigger('@');

    const selectAgent = (agent: AgentDefinition) => {
        agentMenu.insertElement(() => {
            const span = document.createElement('span');
            span.className = 'agent-lozenge';
            span.textContent = `/${agent.name}`;
            span.contentEditable = 'false';
            span.dataset.agent = agent.name;
            if (isCustomAgentDefinition(agent)) {
                span.dataset.customAgentId = agent.customAgentId;
            }
            return span;
        });
        programmaticAutocompleteTriggerRef.current = null;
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
        programmaticAutocompleteTriggerRef.current = null;
    };

    const isOverLimit = inputLength > CHAT_QUERY_LIMIT;
    const hasSendablePayload = (inputLength > 0 && !isIncompleteAgentCommand)
        || selectedFileIds.size > 0
        || mentionCounts.agentMentions > 0
        || mentionCounts.knowledgeMentions > 0
        || usedPromptDrafts.length > 0;
    const isKeyboardPromptPickerOpen = promptMenu.isActive && !isPromptPickerOpen;
    const setPromptSearchTerm = isPromptPickerOpen ? setPromptPickerSearch : promptMenu.setQuery;
    const sendDisabledReason: SendDisabledReason = isLoading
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

    return {
        editorRef,
        fileInputRef,
        inputLength,
        agentMentionCount: mentionCounts.agentMentions,
        knowledgeMentionCount: mentionCounts.knowledgeMentions,
        promptUsageCount: usedPromptDrafts.length,
        queryLimit: CHAT_QUERY_LIMIT,
        interactionMode,
        toggleInteractionMode: () => setInteractionMode(mode => mode === 'CHAT' ? 'AGENT' : 'CHAT'),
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
        openAgentMenu,
        openPromptMenu,
        closePromptDialog,
        renderPendingPrompt,
        promptDialog: {
            prompt: pendingPrompt,
            variables: pendingPromptVariables,
        },
        openKnowledgeMenu,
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
            isOpen: isPromptPickerOpen || promptMenu.isActive,
            filteredPrompts: isKeyboardPromptPickerOpen ? promptMenu.items : promptPickerItems,
            totalCount: promptItems.length,
            activeIndex: promptMenu.activeIndex,
            selectPrompt: selectPromptFromPicker,
            closePicker: closePromptPicker,
            searchTerm: isKeyboardPromptPickerOpen ? promptMenu.query : promptPickerSearch,
            setSearchTerm: setPromptSearchTerm,
            quickFilter: promptQuickFilter,
            setQuickFilter: setPromptQuickFilter,
            insertMode: promptInsertMode,
            setInsertMode: setPromptInsertMode,
            autoFocusSearch: !isKeyboardPromptPickerOpen
        }
    };
};
