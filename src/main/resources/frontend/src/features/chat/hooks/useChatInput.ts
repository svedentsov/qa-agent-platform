import { useRef, KeyboardEvent, ClipboardEvent, useCallback, useEffect, useState } from 'react';
import toast from 'react-hot-toast';
import { ChatAgentMention, PromptUsage, ChatInteractionMode } from '@/types';
import { UserPrompt } from '@/features/prompts/types';
import * as promptApi from '@/features/prompts/api/promptApi';
import { useRouter } from '@/hooks/useRouter';
import {
    getMentionCounts,
    getTrimmedEditorText,
    insertPlainTextAtSelection as insertPlainTextAtSelectionDom,
    replaceCurrentTriggerWithTextAtSelection,
    replaceEditorTextAtEnd,
} from './chatInputEditorDom';
import { getPromptVariables, hashRenderedContent } from './chatInputPromptUtils';
import {
    CHAT_QUERY_LIMIT,
    MentionCounts,
    PromptInsertMode,
    PromptQuickFilter,
    PromptUsageDraft,
} from './chatInputTypes';
import { getChatInputSendState } from './chatInputSendState';
import { resetChatInputComposer } from './chatInputComposerReset';
import { useChatInputData } from './useChatInputData';
import { useChatInputAutocompleteMenus } from './useChatInputAutocompleteMenus';
import { useChatInputHistory } from './useChatInputHistory';
import { useChatInputPromptUrl } from './useChatInputPromptUrl';
import { useChatInputSubmit } from './useChatInputSubmit';
import { useChatInputTransientLayers } from './useChatInputTransientLayers';

export type {
    PromptInsertMode,
    PromptQuickFilter,
    PromptUsageDraft,
    SendDisabledReason,
} from './chatInputTypes';

interface UseChatInputProps {
    onSendMessage: (text: string, fileIds?: string[], knowledgePageIds?: string[], promptUsages?: PromptUsage[], modelName?: string, interactionMode?: ChatInteractionMode, agentMentions?: ChatAgentMention[]) => void;
    onUpload: (file: File) => void;
    onClearSelection: () => void;
    selectedFileIds: Set<string>;
    isLoading: boolean;
    isUploading: boolean;
    selectedModelName?: string;
}

export const useChatInput = ({
    onSendMessage,
    onUpload,
    onClearSelection,
    selectedFileIds,
    isLoading,
    isUploading,
    selectedModelName
}: UseChatInputProps) => {
    const { search, navigate } = useRouter();
    const editorRef = useRef<HTMLDivElement>(null);
    const fileInputRef = useRef<HTMLInputElement>(null);
    const promptInsertRangeRef = useRef<Range | null>(null);
    const programmaticPromptTriggerRef = useRef<Text | null>(null);
    const programmaticAutocompleteTriggerRef = useRef<{ node: Text; triggerChar: '/' | '@' } | null>(null);
    const appliedPromptIdRef = useRef<string | null>(null);
    const [pendingPrompt, setPendingPrompt] = useState<UserPrompt | null>(null);
    const [usedPromptDrafts, setUsedPromptDrafts] = useState<PromptUsageDraft[]>([]);
    const [promptInsertMode, setPromptInsertMode] = useState<PromptInsertMode>('insert');
    const [promptQuickFilter, setPromptQuickFilter] = useState<PromptQuickFilter>('all');
    const [isPromptPickerOpen, setIsPromptPickerOpen] = useState(false);
    const [promptPickerSearch, setPromptPickerSearch] = useState('');
    const [inputLength, setInputLength] = useState(0);
    const [isIncompleteAgentCommand, setIsIncompleteAgentCommand] = useState(false);
    const [mentionCounts, setMentionCounts] = useState<MentionCounts>({ agentMentions: 0, knowledgeMentions: 0 });
    const [interactionMode, setInteractionMode] = useState<ChatInteractionMode>('AGENT');
    const {
        agents,
        pages,
        prompts,
        pendingPromptVariables,
        promptItems,
        promptPickerItems,
    } = useChatInputData({
        pendingPrompt,
        promptQuickFilter,
        promptPickerSearch,
    });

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

    const {
        handleHistoryNavigation,
        pushMessageHistory,
        resetHistoryNavigation,
    } = useChatInputHistory({
        editorRef,
        focusEditorEnd,
        setInputLength,
        setMentionCounts,
        setIsIncompleteAgentCommand,
        setUsedPromptDrafts,
    });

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

    const replaceCurrentTriggerWithText = useCallback((triggerChar: string, text: string) => {
        const editor = editorRef.current;
        if (!editor) return;

        replaceCurrentTriggerWithTextAtSelection(editor, triggerChar, text, focusEditorEnd);
    }, [focusEditorEnd]);

    const replaceEditorText = useCallback((text: string) => {
        const editor = editorRef.current;
        if (!editor) return;

        replaceEditorTextAtEnd(editor, text, focusEditorEnd);
    }, [focusEditorEnd]);

    const resetComposerAfterSubmit = useCallback(() => {
        resetChatInputComposer({
            editorRef,
            setInputLength,
            setIsIncompleteAgentCommand,
            setMentionCounts,
            setUsedPromptDrafts,
        });
        onClearSelection();
        setPendingPrompt(null);
        programmaticPromptTriggerRef.current = null;
        promptInsertRangeRef.current = null;
    }, [onClearSelection]);

    const sendRenderedPrompt = useCallback((prompt: UserPrompt, renderedContent: string, variables: Record<string, unknown>) => {
        const promptUsage = buildPromptUsage(prompt, renderedContent, variables, 'send');
        const fileIds = selectedFileIds.size > 0 ? Array.from(selectedFileIds) : undefined;
        pushMessageHistory(renderedContent);
        onSendMessage(renderedContent, fileIds, undefined, [promptUsage], selectedModelName || undefined, interactionMode);
        resetComposerAfterSubmit();
    }, [buildPromptUsage, interactionMode, onSendMessage, pushMessageHistory, resetComposerAfterSubmit, selectedFileIds, selectedModelName]);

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

    const {
        agentMenu,
        knowledgeMenu,
        promptMenu,
        clearProgrammaticAutocompleteTrigger,
        openAgentMenu,
        openKnowledgeMenu,
        selectAgent,
        selectPage,
    } = useChatInputAutocompleteMenus({
        agents,
        pages,
        promptItems,
        editorRef,
        isLoading,
        programmaticAutocompleteTriggerRef,
        focusEditorEnd,
        onPromptSelected: handlePromptSelected,
    });

    useChatInputPromptUrl({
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
        resetHistoryNavigation();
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
    }, [agentMenu, knowledgeMenu, promptMenu, resetHistoryNavigation]);

    const insertPlainTextAtSelection = useCallback((text: string) => {
        const editor = editorRef.current;
        if (!editor || !text) return;

        insertPlainTextAtSelectionDom(editor, text, focusEditorEnd);

        const trimmedText = getTrimmedEditorText(editor);
        const counts = getMentionCounts(editor);
        setInputLength(trimmedText.length);
        setMentionCounts(counts);
        setIsIncompleteAgentCommand(trimmedText === '/' && counts.agentMentions === 0);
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

    const closeOpenTransientLayer = useChatInputTransientLayers({
        isPromptPickerOpen,
        promptMenu,
        agentMenu,
        knowledgeMenu,
        closePromptPicker,
        clearProgrammaticPromptTrigger,
        clearProgrammaticAutocompleteTrigger,
    });

    const submitMessage = useChatInputSubmit({
        editorRef,
        agents,
        selectedFileIds,
        usedPromptDrafts,
        selectedModelName,
        interactionMode,
        isLoading,
        onSendMessage,
        pushMessageHistory,
        resetComposer: resetComposerAfterSubmit,
    });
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

        if (
            e.key === 'Enter'
            && !e.shiftKey
            && !e.altKey
            && !e.metaKey
            && !e.nativeEvent.isComposing
        ) {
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

    const { isOverLimit, sendDisabledReason } = getChatInputSendState({
        inputLength,
        isIncompleteAgentCommand,
        selectedFileCount: selectedFileIds.size,
        mentionCounts,
        promptUsageCount: usedPromptDrafts.length,
        isLoading,
        isUploading,
    });
    const isKeyboardPromptPickerOpen = promptMenu.isActive && !isPromptPickerOpen;
    const setPromptSearchTerm = isPromptPickerOpen ? setPromptPickerSearch : promptMenu.setQuery;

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
