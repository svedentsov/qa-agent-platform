import { useState, useCallback, KeyboardEvent, RefObject } from 'react';

interface AutocompleteOptions<T> {
    triggerChar: string;
    items: T[];
    filterFn: (item: T, query: string) => boolean;
    onSelect: (item: T) => void;
    editorRef: RefObject<HTMLElement>;
}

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

        const lastTrigger = cursorContent.lastIndexOf(triggerChar);

        if (lastTrigger !== -1) {
            const afterTrigger = cursorContent.slice(lastTrigger + 1);
            if (!afterTrigger.includes(' ')) {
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
        if (!selection || !selection.rangeCount) return;

        const range = selection.getRangeAt(0);
        const textNode = range.startContainer;
        const content = textNode.textContent || '';
        const lastTriggerIdx = content.lastIndexOf(triggerChar, range.startOffset - 1);

        if (lastTriggerIdx === -1) return;

        range.setStart(textNode, lastTriggerIdx);
        range.deleteContents();

        const element = renderNode();
        range.insertNode(element);

        const space = document.createTextNode('\u00A0');
        element.after(space);

        const newRange = document.createRange();
        newRange.setStartAfter(space);
        newRange.collapse(true);
        selection.removeAllRanges();
        selection.addRange(newRange);

        setIsOpen(false);
        editorRef.current?.focus();
        editorRef.current?.dispatchEvent(new InputEvent('input', { bubbles: true }));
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
        isOpen: isOpen && filteredItems.length > 0,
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
