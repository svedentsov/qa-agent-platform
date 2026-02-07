import { useState, useRef, KeyboardEvent, useCallback, useEffect } from 'react';
import { useQuery } from '@tanstack/react-query';
import { api } from '@/api';
import { AgentDefinition, KnowledgePage } from '@/types';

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
    onUpload,
    onClearSelection,
    selectedFileIds,
    isLoading,
    isUploading
}: UseChatInputProps) => {
    const editorRef = useRef<HTMLDivElement>(null);
    const fileInputRef = useRef<HTMLInputElement>(null);

    const [isMentionOpen, setIsMentionOpen] = useState(false);
    const [mentionQuery, setMentionQuery] = useState('');
    const [mentionActiveIndex, setMentionActiveIndex] = useState(0);

    const [isKnowledgeOpen, setIsKnowledgeOpen] = useState(false);
    const [knowledgeQuery, setKnowledgeQuery] = useState('');
    const [knowledgeActiveIndex, setKnowledgeActiveIndex] = useState(0);

    const { data: agents = [] } = useQuery({ queryKey: ['agents-list'], queryFn: api.getAgents });
    const { data: pages = [] } = useQuery({ queryKey: ['knowledge-pages-list'], queryFn: api.getKnowledgePages });

    const filteredAgents = agents.filter(a => a.name.toLowerCase().includes(mentionQuery.toLowerCase())).slice(0, 8);
    const filteredPages = pages.filter(p => p.title.toLowerCase().includes(knowledgeQuery.toLowerCase())).slice(0, 8);

    const handleInput = useCallback(() => {
        const editor = editorRef.current;
        if (editor) {
            // Очищаем поле от пустых элементов для корректного отображения placeholder
            const text = editor.innerText.trim();
            if (text === '') {
                editor.innerHTML = '';
            }
        }

        const selection = window.getSelection();
        if (!selection || selection.rangeCount === 0) return;

        const range = selection.getRangeAt(0);
        
        // Получаем текст до курсора из всего редактора, а не только текущего узла
        let cursorContent = '';
        try {
            // Создаем временный range от начала редактора до позиции курсора
            const tempRange = document.createRange();
            tempRange.selectNodeContents(editorRef.current!);
            tempRange.setEnd(range.startContainer, range.startOffset);
            cursorContent = tempRange.toString();
        } catch {
            // Fallback на старый способ
            const rangeText = range.startContainer.textContent || '';
            cursorContent = rangeText.slice(0, range.startOffset);
        }
        
        const lastSlash = cursorContent.lastIndexOf('/');
        const lastAt = cursorContent.lastIndexOf('@');
        
        // Проверяем, что после / или @ нет пробела (т.е. мы находимся сразу после триггера)
        const afterSlash = cursorContent.slice(lastSlash + 1);
        const afterAt = cursorContent.slice(lastAt + 1);
        
        // Для агентов: / должен быть последним триггером и после него не должно быть пробела
        if (lastSlash !== -1 && (lastSlash > lastAt) && !afterSlash.includes(' ')) {
            setMentionQuery(afterSlash);
            setIsMentionOpen(true);
            setIsKnowledgeOpen(false);
            return;
        }
        
        // Для знаний: @ должен быть последним триггером и после него не должно быть пробела
        if (lastAt !== -1 && (lastAt > lastSlash) && !afterAt.includes(' ')) {
            setKnowledgeQuery(afterAt);
            setIsKnowledgeOpen(true);
            setIsMentionOpen(false);
            return;
        }

        setIsMentionOpen(false);
        setIsKnowledgeOpen(false);
    }, []);

    const insertElementAtCursor = (element: HTMLElement, triggerChar: string) => {
        const selection = window.getSelection();
        if (!selection || !selection.rangeCount) return;
        const range = selection.getRangeAt(0);
        const textNode = range.startContainer;
        const content = textNode.textContent || '';
        const lastTriggerIdx = content.lastIndexOf(triggerChar, range.startOffset - 1);
        if (lastTriggerIdx === -1) return;
        range.setStart(textNode, lastTriggerIdx);
        range.deleteContents();
        range.insertNode(element);

        const space = document.createTextNode('\u00A0');
        element.after(space);

        const newRange = document.createRange();
        newRange.setStartAfter(space);
        newRange.collapse(true);
        selection.removeAllRanges();
        selection.addRange(newRange);

        setIsMentionOpen(false);
        setIsKnowledgeOpen(false);
        editorRef.current?.focus();
    };

    const selectAgent = (agent: AgentDefinition) => {
        const span = document.createElement('span');
        span.className = 'agent-lozenge';
        span.textContent = `/${agent.name}`;
        span.contentEditable = 'false';
        span.dataset.agent = agent.name;
        insertElementAtCursor(span, '/');
    };

    const selectPage = (page: KnowledgePage) => {
        const span = document.createElement('span');
        span.className = 'knowledge-lozenge';
        span.textContent = `@${page.title}`;
        span.contentEditable = 'false';
        span.dataset.pageId = page.id;
        insertElementAtCursor(span, '@');
    };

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

    // Закрываем меню при клике вне области поля ввода
    useEffect(() => {
        const handleClickOutside = (e: MouseEvent) => {
            const editor = editorRef.current;
            if (!editor) return;
            
            // Проверяем, был ли клик вне редактора
            if (!editor.contains(e.target as Node)) {
                setIsMentionOpen(false);
                setIsKnowledgeOpen(false);
            }
        };

        document.addEventListener('mousedown', handleClickOutside);
        return () => document.removeEventListener('mousedown', handleClickOutside);
    }, []);

    const handleKeyDown = (e: KeyboardEvent<HTMLDivElement>) => {
        const isOpen = isMentionOpen || isKnowledgeOpen;
        const list = isMentionOpen ? filteredAgents : filteredPages;
        const index = isMentionOpen ? mentionActiveIndex : knowledgeActiveIndex;
        const setIndex = isMentionOpen ? setMentionActiveIndex : setKnowledgeActiveIndex;

        if (isOpen && list.length > 0) {
            if (e.key === 'ArrowDown') { e.preventDefault(); setIndex((index + 1) % list.length); return; }
            if (e.key === 'ArrowUp') { e.preventDefault(); setIndex((index - 1 + list.length) % list.length); return; }
            if (e.key === 'Enter' || e.key === 'Tab') {
                e.preventDefault();
                isMentionOpen ? selectAgent(list[index] as AgentDefinition) : selectPage(list[index] as KnowledgePage);
                return;
            }
            if (e.key === 'Escape') { e.preventDefault(); setIsMentionOpen(false); setIsKnowledgeOpen(false); return; }
        }

        if (e.key === 'Enter' && !e.shiftKey) {
            e.preventDefault();
            submitMessage();
        }
    };

    const closeMentionMenu = () => setIsMentionOpen(false);
    const closeKnowledgeMenu = () => setIsKnowledgeOpen(false);
    const toggleKnowledgeMenu = () => setIsKnowledgeOpen(prev => !prev);

    return {
        editorRef, fileInputRef,
        isSendDisabled: isLoading || isUploading,
        handleAttachClick: () => fileInputRef.current?.click(),
        handleInput, handleKeyDown, submitMessage,
        closeMentionMenu, closeKnowledgeMenu, toggleKnowledgeMenu,
        isKnowledgeOpen,
        mentionState: { isOpen: isMentionOpen && filteredAgents.length > 0, filteredAgents, activeIndex: mentionActiveIndex, selectAgent },
        knowledgeState: { isOpen: isKnowledgeOpen && filteredPages.length > 0, filteredPages, activeIndex: knowledgeActiveIndex, selectPage }
    };
};
