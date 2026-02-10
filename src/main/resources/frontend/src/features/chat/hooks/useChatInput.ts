import { useRef, KeyboardEvent, useCallback } from 'react';
import { useQuery } from '@tanstack/react-query';
import { api } from '@/api';
import { AgentDefinition, KnowledgePage } from '@/types';
import { useAutocompleteMenu } from './useAutocompleteMenu';

interface UseChatInputProps {
    onSendMessage: (text: string, fileIds?: string[], knowledgePageIds?: string[]) => void;
    onUpload: (file: File) => void;
    onClearSelection: () => void;
    selectedFileIds: Set<string>;
    isLoading: boolean;
    isUploading: boolean;
}

export const useChatInput = ({
    onSendMessage,
    onClearSelection,
    selectedFileIds,
    isLoading,
    isUploading
}: UseChatInputProps) => {
    const editorRef = useRef<HTMLDivElement>(null);
    const fileInputRef = useRef<HTMLInputElement>(null);

    const { data: agents = [] } = useQuery({
        queryKey: ['agents-list'],
        queryFn: api.getAgents
    });

    const { data: pages = [] } = useQuery({
        queryKey: ['knowledge-pages-list'],
        queryFn: api.getKnowledgePages
    });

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

    const handleInput = useCallback(() => {
        const editor = editorRef.current;
        if (editor && editor.innerText.trim() === '') {
            editor.innerHTML = '';
        }

        agentMenu.handleInput();
        knowledgeMenu.handleInput();
    }, [agentMenu, knowledgeMenu]);

    const submitMessage = () => {
        const editor = editorRef.current;
        if (!editor || isLoading) return;

        const text = editor.innerText.trim();
        const pageIds: string[] = [];

        editor.querySelectorAll('.knowledge-lozenge').forEach(el => {
            const id = (el as HTMLElement).dataset.pageId;
            if (id) pageIds.push(id);
        });

        if (!text && selectedFileIds.size === 0 && pageIds.length === 0) return;

        onSendMessage(text, Array.from(selectedFileIds), pageIds);
        editor.innerHTML = '';
        onClearSelection();
    };

    const handleKeyDown = (e: KeyboardEvent<HTMLDivElement>) => {
        if (agentMenu.handleKeyDown(e)) return;
        if (knowledgeMenu.handleKeyDown(e)) return;

        if (e.key === 'Enter' && !e.shiftKey) {
            e.preventDefault();
            submitMessage();
        }
    };

    const toggleKnowledgeMenu = () => {
        // Логика программного открытия меню (например, по кнопке)
        // можно добавить метод toggle в useAutocompleteMenu при необходимости
    };

    return {
        editorRef,
        fileInputRef,
        isSendDisabled: isLoading || isUploading,
        handleAttachClick: () => fileInputRef.current?.click(),
        handleInput,
        handleKeyDown,
        submitMessage,
        toggleKnowledgeMenu,
        mentionState: {
            isOpen: agentMenu.isOpen,
            filteredAgents: agentMenu.items,
            activeIndex: agentMenu.activeIndex,
            selectAgent: agentMenu.insertElement
        },
        knowledgeState: {
            isOpen: knowledgeMenu.isOpen,
            filteredPages: knowledgeMenu.items,
            activeIndex: knowledgeMenu.activeIndex,
            selectPage: knowledgeMenu.insertElement
        }
    };
};
