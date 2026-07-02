import { FC, KeyboardEvent, MouseEvent, useEffect, useRef, useState } from 'react';
import { Input } from '../../../components/elements';
import { SelectionPopover, selectionPopoverStyles } from '@/components/shared/molecules';
import { UserPrompt } from '../../prompts/types';
import styles from './ChatInput.module.css';
import { PromptInsertMode, PromptQuickFilter } from '../hooks/chatInputTypes';

interface PromptPickerMenuProps {
    isOpen: boolean;
    prompts: UserPrompt[];
    searchTerm: string;
    onClose: () => void;
    onSearchTermChange: (value: string) => void;
    onSelectPrompt: (prompt: UserPrompt) => void;
    insertMode: PromptInsertMode;
    onInsertModeChange: (mode: PromptInsertMode) => void;
    quickFilter: PromptQuickFilter;
    onQuickFilterChange: (filter: PromptQuickFilter) => void;
    autoFocusSearch?: boolean;
}

const INSERT_MODE_OPTIONS: Array<{ value: PromptInsertMode; label: string }> = [
    { value: 'insert', label: 'Вставить' },
    { value: 'replace', label: 'Заменить' },
    { value: 'send', label: 'Отправить' },
];

const QUICK_FILTER_OPTIONS: Array<{ value: PromptQuickFilter; label: string }> = [
    { value: 'all', label: 'Все' },
    { value: 'popular', label: 'Популярные' },
    { value: 'recent', label: 'Недавние' },
    { value: 'withoutVariables', label: 'Без переменных' },
];

const formatPromptMeta = (prompt: UserPrompt) => {
    const variablesCount = prompt.variables?.length ?? 0;
    const parts = [
        prompt.categoryName || 'Без категории',
        variablesCount > 0 ? `${variablesCount} перем.` : 'без переменных',
        `${prompt.usageCount ?? 0} исп.`,
    ];
    return parts.join(' · ');
};

export const PromptPickerMenu: FC<PromptPickerMenuProps> = ({
    isOpen,
    prompts,
    searchTerm,
    onClose,
    onSearchTermChange,
    onSelectPrompt,
    insertMode,
    onInsertModeChange,
    quickFilter,
    onQuickFilterChange,
    autoFocusSearch = true,
}) => {
    const popoverRef = useRef<HTMLDivElement>(null);
    const [selectedPromptId, setSelectedPromptId] = useState<string | null>(null);

    useEffect(() => {
        if (!isOpen) return;

        const handlePointerDown = (event: globalThis.PointerEvent) => {
            const target = event.target;
            const targetElement = target instanceof Element
                ? target
                : target instanceof Node
                    ? target.parentElement
                    : null;
            if (targetElement?.closest('[data-prompt-picker-root="true"]')) {
                return;
            }
            if (target instanceof Node && popoverRef.current?.contains(target)) {
                return;
            }
            onClose();
        };

        document.addEventListener('pointerdown', handlePointerDown);
        return () => {
            document.removeEventListener('pointerdown', handlePointerDown);
        };
    }, [isOpen, onClose]);

    useEffect(() => {
        if (!isOpen) return;

        setSelectedPromptId(current => {
            if (current && prompts.some(prompt => prompt.id === current)) {
                return current;
            }
            return prompts[0]?.id ?? null;
        });
    }, [isOpen, prompts]);

    const selectedPrompt = prompts.find(prompt => prompt.id === selectedPromptId) ?? prompts[0] ?? null;

    const handleListKeyDown = (event: KeyboardEvent<HTMLDivElement>) => {
        if (event.key === 'Escape') {
            event.preventDefault();
            onClose();
            return;
        }

        if (prompts.length === 0) return;

        const selectedIndex = Math.max(0, prompts.findIndex(prompt => prompt.id === selectedPrompt?.id));

        if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
            event.preventDefault();
            const direction = event.key === 'ArrowDown' ? 1 : -1;
            const nextIndex = (selectedIndex + direction + prompts.length) % prompts.length;
            setSelectedPromptId(prompts[nextIndex].id);
            return;
        }

        if (event.key === 'Enter' && selectedPrompt) {
            event.preventDefault();
            onSelectPrompt(selectedPrompt);
        }
    };

    return (
        <SelectionPopover
            ref={popoverRef}
            align="start"
            size="sm"
            role="dialog"
            aria-label="Выбрать промпт"
            data-prompt-picker-root="true"
            onKeyDown={handleListKeyDown}
        >
            <div className={selectionPopoverStyles.header}>
                <label className={selectionPopoverStyles.search}>
                    <Input
                        value={searchTerm}
                        onChange={event => onSearchTermChange(event.target.value)}
                        onKeyDown={event => {
                            if (event.key === 'Escape') onClose();
                        }}
                        placeholder="Поиск"
                        autoFocus={autoFocusSearch}
                    />
                    {searchTerm && (
                        <button
                            type="button"
                            className={selectionPopoverStyles.clearButton}
                            data-button-height="auto"
                            onMouseDown={(event: MouseEvent<HTMLButtonElement>) => event.preventDefault()}
                            onClick={() => onSearchTermChange('')}
                            aria-label="Очистить поиск"
                        >
                            ×
                        </button>
                    )}
                </label>
            </div>
            <div
                className={styles.promptMenuControls}
                onPointerDown={event => event.stopPropagation()}
                onMouseDown={event => event.stopPropagation()}
            >
                    <div className={styles.promptControlGroup} role="group" aria-label="Режим применения промпта">
                        {INSERT_MODE_OPTIONS.map(option => (
                            <button
                                key={option.value}
                                type="button"
                                className={`${styles.promptControlButton} ${insertMode === option.value ? styles.activePromptControl : ''}`}
                                aria-pressed={insertMode === option.value}
                                onClick={() => onInsertModeChange(option.value)}
                            >
                                {option.label}
                            </button>
                        ))}
                    </div>
                    <div className={styles.promptControlGroup} role="group" aria-label="Фильтр промптов">
                        {QUICK_FILTER_OPTIONS.map(option => (
                            <button
                                key={option.value}
                                type="button"
                                className={`${styles.promptControlButton} ${quickFilter === option.value ? styles.activePromptControl : ''}`}
                                aria-pressed={quickFilter === option.value}
                                onClick={() => onQuickFilterChange(option.value)}
                            >
                                {option.label}
                            </button>
                        ))}
                    </div>
            </div>

            <div className={selectionPopoverStyles.list} role="listbox" aria-label="Промпты" tabIndex={0}>
                {prompts.map(prompt => (
                    <button
                        key={prompt.id}
                        type="button"
                        className={`${selectionPopoverStyles.item} ${selectedPrompt?.id === prompt.id ? selectionPopoverStyles.itemActive : ''}`}
                        data-button-height="auto"
                        onMouseEnter={() => setSelectedPromptId(prompt.id)}
                        onClick={() => onSelectPrompt(prompt)}
                        role="option"
                        aria-selected={selectedPrompt?.id === prompt.id}
                    >
                        <span className={selectionPopoverStyles.itemContent}>
                            <span className={selectionPopoverStyles.itemTitle}>{prompt.name}</span>
                            <span className={selectionPopoverStyles.itemDescription}>
                                {prompt.description || formatPromptMeta(prompt)}
                            </span>
                        </span>
                    </button>
                ))}

                {prompts.length === 0 && (
                    <div className={selectionPopoverStyles.emptyState}>
                        Промпты не найдены
                    </div>
                )}
            </div>
        </SelectionPopover>
    );
};
