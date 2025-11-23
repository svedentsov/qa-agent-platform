import React, { useEffect, useRef, useMemo, useLayoutEffect } from 'react';
import { useQuery } from '@tanstack/react-query';
import { api } from '../../api';
import { AlertCircle, Terminal } from 'lucide-react';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { usePromptStore } from './usePromptStore';
import { useSlidingHighlight } from '../../hooks/useSlidingHighlight';
import { useDebounce } from '../../hooks/useDebounce'; // Импортируем useDebounce
import { TextHighlighter } from '../../components/TextHighlighter';
import { SearchInput } from '../../components/SearchInput';
import { PromptSummary } from '../../types';
import styles from './PromptEditorPage.module.css';

export const PromptEditorPage = () => {
    const setTitle = usePageTitleStore(s => s.setTitle);
    const {
        selectedPrompt, setSelectedPrompt,
        content, setContent,
        isDirty, setIsDirty,
        searchTerm,
        setSearchTerm
    } = usePromptStore();

    const navListRef = useRef<HTMLUListElement>(null);
    const textareaRef = useRef<HTMLTextAreaElement>(null);
    const backdropRef = useRef<HTMLDivElement>(null);
    const searchInputRef = useRef<HTMLInputElement>(null);

    // 1. Используем useDebounce для задержки подсветки, как в чате.
    // Это предотвращает лишние ре-рендеры тяжелого компонента подсветки при быстром вводе.
    const debouncedSearchTerm = useDebounce(searchTerm, 300);

    useEffect(() => {
        setTitle('Редактор промптов');
        return () => {
            setTitle(null);
        };
    }, [setTitle]);

    useEffect(() => {
        const handleKeyDown = (e: KeyboardEvent) => {
            const isCtrlOrMeta = e.ctrlKey || e.metaKey;
            const isFindKey = e.key.toLowerCase() === 'f' || e.key.toLowerCase() === 'а';

            if (isCtrlOrMeta && isFindKey) {
                e.preventDefault();
                searchInputRef.current?.focus();
            }
        };

        document.addEventListener('keydown', handleKeyDown);
        return () => document.removeEventListener('keydown', handleKeyDown);
    }, []);

    const {
        data: prompts = [],
        isLoading: isListLoading,
        error: listError
    } = useQuery<PromptSummary[]>({
        queryKey: ['prompts'],
        queryFn: api.getPromptsList
    });

    const { data: fetchedContent, isFetching: isContentLoading } = useQuery({
        queryKey: ['prompt', selectedPrompt],
        queryFn: () => selectedPrompt ? api.getPromptContent(selectedPrompt) : Promise.resolve(''),
        enabled: !!selectedPrompt,
        staleTime: 0
    });

    useEffect(() => {
        if (fetchedContent !== undefined && selectedPrompt && !isDirty) {
            setContent(fetchedContent);
        }
    }, [fetchedContent, selectedPrompt, setContent, isDirty]);

    useLayoutEffect(() => {
        if (selectedPrompt && !isListLoading && navListRef.current) {
            const activeElement = navListRef.current.querySelector(`[data-highlight-id="${selectedPrompt}"]`);
            if (activeElement) {
                activeElement.scrollIntoView({ block: 'nearest' });
            }
        }
    }, [selectedPrompt, isListLoading]);

    const filteredPrompts = useMemo(() => {
        if (!searchTerm.trim()) return prompts;
        const searchTokens = searchTerm.toLowerCase().trim().split(/\s+/);
        return prompts.filter(p => {
            const nameLower = p.name.toLowerCase();
            const contentLower = p.content.toLowerCase();
            return searchTokens.every(token =>
                nameLower.includes(token) || contentLower.includes(token)
            );
        });
    }, [prompts, searchTerm]);

    const highlightStyle = useSlidingHighlight(
        navListRef,
        selectedPrompt,
        { direction: 'vertical' },
        [filteredPrompts]
    );

    const handleSelect = (name: string) => {
        if (isDirty && name !== selectedPrompt && !window.confirm('Есть несохраненные изменения. Перейти?')) {
            return;
        }
        if (name !== selectedPrompt) {
            setIsDirty(false);
            setSelectedPrompt(name);
        }
    };

    const handleScroll = (e: React.UIEvent<HTMLTextAreaElement>) => {
        if (backdropRef.current) {
            backdropRef.current.scrollTop = e.currentTarget.scrollTop;
            backdropRef.current.scrollLeft = e.currentTarget.scrollLeft;
        }
    };

    return (
        <div className={styles.container}>
            <aside className={styles.sidebar}>
                <div className={styles.sidebarTop}>
                    <SearchInput
                        ref={searchInputRef}
                        value={searchTerm}
                        onChange={setSearchTerm}
                        placeholder="Поиск шаблонов (Ctrl+F)..."
                        isAlwaysHighlighted={!!searchTerm}
                    />
                </div>

                <div className={`${styles.promptList} customScrollbar`}>
                    {isListLoading && <div className={styles.item}>Загрузка...</div>}

                    {listError && (
                        <div className={styles.errorState}>
                            <AlertCircle size={16} />
                            <span>Ошибка загрузки</span>
                        </div>
                    )}

                    {!isListLoading && !listError && prompts.length === 0 && (
                        <div className={styles.item}>Нет доступных шаблонов</div>
                    )}

                    {!isListLoading && filteredPrompts.length === 0 && prompts.length > 0 && (
                        <div className={styles.item}>Ничего не найдено</div>
                    )}

                    {!isListLoading && filteredPrompts.length > 0 && (
                        <div className={styles.navListWrapper}>
                            <div className={styles.highlight} style={highlightStyle} />

                            <ul ref={navListRef} className={styles.navList}>
                                {filteredPrompts.map((p: PromptSummary) => (
                                    <li key={p.name} data-highlight-id={p.name}>
                                        <button
                                            className={`${styles.promptItem} ${selectedPrompt === p.name ? styles.active : ''}`}
                                            onClick={() => handleSelect(p.name)}
                                            title={p.name}
                                        >
                                            <span className={styles.promptName}>
                                                {/* Подсветка в списке тоже использует debounced значение для синхронности */}
                                                <TextHighlighter highlight={debouncedSearchTerm}>
                                                    {p.name}
                                                </TextHighlighter>
                                            </span>
                                        </button>
                                    </li>
                                ))}
                            </ul>
                        </div>
                    )}
                </div>
            </aside>

            <div className={styles.editorArea}>
                {selectedPrompt ? (
                    <div className={styles.editorContent}>
                        {isContentLoading && !content ? (
                            <div className={styles.emptyState}>
                                <div className={styles.spinner}></div>
                                <span>Загрузка текста...</span>
                            </div>
                        ) : (
                            <>
                                {/*
                                    Слой "Backdrop" находится под textarea.
                                    Он отображает тот же текст, но с примененной подсветкой (mark теги).
                                    Textarea имеет прозрачный цвет текста, но видимый курсор (caret).
                                */}
                                <div
                                    ref={backdropRef}
                                    className={`${styles.backdrop} ${styles.editorTypography} customScrollbar`}
                                    aria-hidden="true"
                                >
                                    {/* 2. Передаем debouncedSearchTerm в TextHighlighter */}
                                    <TextHighlighter highlight={debouncedSearchTerm}>
                                        {content + ' '}
                                    </TextHighlighter>
                                </div>

                                <textarea
                                    ref={textareaRef}
                                    className={`${styles.textarea} ${styles.editorTypography} customScrollbar`}
                                    value={content}
                                    onChange={(e) => {
                                        setContent(e.target.value);
                                        setIsDirty(true);
                                    }}
                                    onScroll={handleScroll}
                                    spellCheck={false}
                                    placeholder="Содержимое шаблона..."
                                />
                            </>
                        )}
                    </div>
                ) : (
                    <div className={styles.emptyState}>
                        <Terminal size={48} strokeWidth={1} />
                        <p>Выберите шаблон для редактирования</p>
                    </div>
                )}
            </div>
        </div>
    );
};
