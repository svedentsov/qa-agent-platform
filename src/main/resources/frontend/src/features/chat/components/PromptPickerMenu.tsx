import { FC } from 'react';
import { FileText } from 'lucide-react';
import { UserPrompt } from '../../prompts/types';
import { PromptInsertMode } from '../hooks/useChatInput';
import styles from './ChatInput.module.css';

type PromptQuickFilter = 'all' | 'popular' | 'recent' | 'category' | 'withoutVariables';

interface PromptPickerMenuProps {
    prompts: UserPrompt[];
    activeIndex: number;
    insertMode: PromptInsertMode;
    quickFilter: PromptQuickFilter;
    onInsertModeChange: (mode: PromptInsertMode) => void;
    onQuickFilterChange: (filter: PromptQuickFilter) => void;
    onSelectPrompt: (prompt: UserPrompt) => void;
}

const insertModes: Array<{ id: PromptInsertMode; label: string }> = [
    { id: 'insert', label: 'Вставить' },
    { id: 'replace', label: 'Заменить' },
    { id: 'send', label: 'Отправить' },
];

const quickFilters: Array<{ id: PromptQuickFilter; label: string }> = [
    { id: 'all', label: 'Все' },
    { id: 'popular', label: 'Популярные' },
    { id: 'recent', label: 'Недавние' },
    { id: 'category', label: 'Категория' },
    { id: 'withoutVariables', label: 'Без переменных' },
];

export const PromptPickerMenu: FC<PromptPickerMenuProps> = ({
    prompts,
    activeIndex,
    insertMode,
    quickFilter,
    onInsertModeChange,
    onQuickFilterChange,
    onSelectPrompt,
}) => (
    <div className={styles.mentionMenu} role="menu">
        <div className={styles.promptMenuControls} onMouseDown={(e) => e.preventDefault()}>
            <div className={styles.promptControlGroup} aria-label="Режим вставки промпта">
                {insertModes.map(option => (
                    <button
                        key={option.id}
                        type="button"
                        className={`${styles.promptControlButton} ${insertMode === option.id ? styles.activePromptControl : ''}`}
                        onClick={() => onInsertModeChange(option.id)}
                    >
                        {option.label}
                    </button>
                ))}
            </div>
            <div className={styles.promptControlGroup} aria-label="Фильтр промптов">
                {quickFilters.map(option => (
                    <button
                        key={option.id}
                        type="button"
                        className={`${styles.promptControlButton} ${quickFilter === option.id ? styles.activePromptControl : ''}`}
                        onClick={() => onQuickFilterChange(option.id)}
                    >
                        {option.label}
                    </button>
                ))}
            </div>
        </div>

        {prompts.map((prompt, idx) => (
            <div
                key={prompt.id}
                className={`${styles.mentionItem} ${styles.promptMentionItem} ${idx === activeIndex ? styles.active : ''}`}
                onMouseDown={(e) => {
                    e.preventDefault();
                    e.stopPropagation();
                    if (e.button === 0) {
                        onSelectPrompt(prompt);
                    }
                }}
                onContextMenu={(e) => {
                    e.preventDefault();
                    e.stopPropagation();
                }}
            >
                <FileText className={styles.mentionItemIcon} />
                <span className={styles.promptItemContent}>
                    <strong>{prompt.name}</strong>
                    <span className={styles.promptItemMeta}>
                        {prompt.categoryName || 'Без категории'}
                        {prompt.description ? ` · ${prompt.description}` : ''}
                    </span>
                </span>
            </div>
        ))}

        {prompts.length === 0 && (
            <div className={styles.promptEmptyState}>Промпты не найдены</div>
        )}
    </div>
);
