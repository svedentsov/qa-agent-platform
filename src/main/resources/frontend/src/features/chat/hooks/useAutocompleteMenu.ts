import { useState, useCallback, KeyboardEvent, RefObject } from 'react';

interface AutocompleteOptions<T> {
    triggerChar: string;
    items: T[];
    filterFn: (item: T, query: string) => boolean;
    onSelect: (item: T) => void;
    editorRef: RefObject<HTMLElement>;
}

const findTriggerBeforeCaret = (
    editor: HTMLElement,
    range: Range,
    triggerChar: string
): { node: Text; index: number } | null => {
    const cursorRange = document.createRange();
    cursorRange.selectNodeContents(editor);
    cursorRange.setEnd(range.startContainer, range.startOffset);

    const cursorContent = cursorRange.toString();
    const triggerIndex = findLastAutocompleteTriggerIndex(cursorContent, triggerChar);
    if (triggerIndex === -1) {
        return null;
    }

    const walker = document.createTreeWalker(editor, NodeFilter.SHOW_TEXT);
    let traversed = 0;
    let current = walker.nextNode();

    while (current) {
        const text = current.textContent || '';
        const nextTraversed = traversed + text.length;
        if (triggerIndex >= traversed && triggerIndex < nextTraversed) {
            return {
                node: current as Text,
                index: triggerIndex - traversed,
            };
        }
        traversed = nextTraversed;
        current = walker.nextNode();
    }

    return null;
};

const isTriggerBoundary = (content: string, index: number): boolean => (
    index === 0 || /\s/.test(content.charAt(index - 1))
);

const findLastAutocompleteTriggerIndex = (content: string, triggerChar: string): number => {
    let index = content.lastIndexOf(triggerChar);

    while (index !== -1) {
        if (isTriggerBoundary(content, index)) {
            return index;
        }
        index = content.lastIndexOf(triggerChar, index - 1);
    }

    return -1;
};

export function useAutocompleteMenu<T>({
    triggerChar,
    items,
    filterFn,
    onSelect,
    editorRef
}: AutocompleteOptions<T>) {
    const [isOpen, setIsOpen] = useState(false);
    const [query, setQuery] = useState('');
    const [activeIndex, setActiveIndex] = useState(0);

    const filteredItems = isOpen ? items.filter(item => filterFn(item, query)).slice(0, 8) : [];

    const handleInput = useCallback(() => {
        const selection = window.getSelection();
        if (!selection || selection.rangeCount === 0) return;

        const range = selection.getRangeAt(0);
        let cursorContent = '';

        try {
            const tempRange = document.createRange();
            if (editorRef.current) {
                tempRange.selectNodeContents(editorRef.current);
                tempRange.setEnd(range.startContainer, range.startOffset);
                cursorContent = tempRange.toString();
            }
        } catch {
            const rangeText = range.startContainer.textContent || '';
            cursorContent = rangeText.slice(0, range.startOffset);
        }

        const lastTrigger = findLastAutocompleteTriggerIndex(cursorContent, triggerChar);

        if (lastTrigger !== -1) {
            const afterTrigger = cursorContent.slice(lastTrigger + 1);
            if (!/\s/.test(afterTrigger)) {
                setQuery(afterTrigger);
                setIsOpen(true);
                setActiveIndex(0);
                return;
            }
        }

        setIsOpen(false);
    }, [triggerChar, editorRef]);

    const insertElement = useCallback((renderNode: () => HTMLElement) => {
        const selection = window.getSelection();
        const editor = editorRef.current;
        if (!selection || !selection.rangeCount || !editor) return;

        const range = selection.getRangeAt(0);
        const trigger = findTriggerBeforeCaret(editor, range, triggerChar);

        if (!trigger) return;

        const replaceRange = document.createRange();
        replaceRange.setStart(trigger.node, trigger.index);
        replaceRange.setEnd(range.startContainer, range.startOffset);
        replaceRange.deleteContents();

        const element = renderNode();
        replaceRange.insertNode(element);

        const space = document.createTextNode('\u00A0');
        element.after(space);

        editor.focus({ preventScroll: true });

        const newRange = document.createRange();
        newRange.setStartAfter(space);
        newRange.collapse(true);
        selection.removeAllRanges();
        selection.addRange(newRange);

        setIsOpen(false);
        editor.dispatchEvent(new InputEvent('input', { bubbles: true }));
    }, [triggerChar, editorRef]);

    const handleKeyDown = useCallback((e: KeyboardEvent) => {
        if (!isOpen) return false;

        if (e.key === 'Escape') {
            e.preventDefault();
            setIsOpen(false);
            return true;
        }

        if (filteredItems.length === 0) return false;

        if (e.key === 'ArrowDown') {
            e.preventDefault();
            setActiveIndex(prev => (prev + 1) % filteredItems.length);
            return true;
        }
        if (e.key === 'ArrowUp') {
            e.preventDefault();
            setActiveIndex(prev => (prev - 1 + filteredItems.length) % filteredItems.length);
            return true;
        }
        if (e.key === 'Enter' || e.key === 'Tab') {
            e.preventDefault();
            setIsOpen(false);
            onSelect(filteredItems[activeIndex]);
            return true;
        }

        return false;
    }, [isOpen, filteredItems, activeIndex, onSelect]);

    return {
        isOpen,
        isActive: isOpen,
        query,
        setQuery,
        items: filteredItems,
        activeIndex,
        handleInput,
        handleKeyDown,
        insertElement,
        close: () => {
            setIsOpen(false);
            setQuery('');
        }
    };
}
