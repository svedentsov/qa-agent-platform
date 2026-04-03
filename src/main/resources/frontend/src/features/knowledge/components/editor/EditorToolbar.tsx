/**
 * Тулбар для редактора с кнопками форматирования
 * Унифицированный дизайн с группировкой, shortcuts и расширяемостью
 * 
 * Функции:
 * - Keyboard navigation в dropdown (стрелки, Enter, Escape)
 * - Контекстная адаптация (определение текущего блока)
 * - Динамическое включение/отключение кнопок
 */
import React, { FC, useCallback, useState, useRef, useEffect, useMemo } from 'react';
import { useLexicalComposerContext } from '@lexical/react/LexicalComposerContext';
import {
    $getSelection,
    $isRangeSelection,
    UNDO_COMMAND,
    REDO_COMMAND,
    $createParagraphNode,
    FORMAT_ELEMENT_COMMAND,
    $isElementNode,
    $getRoot,
    $createTextNode,
} from 'lexical';
import { $convertFromMarkdownString, $convertToMarkdownString } from '@lexical/markdown';
import { $createHeadingNode, $createQuoteNode, HeadingTagType, $isHeadingNode } from '@lexical/rich-text';
import { $setBlocksType } from '@lexical/selection';
import {
    INSERT_ORDERED_LIST_COMMAND,
    INSERT_UNORDERED_LIST_COMMAND,
    INSERT_CHECK_LIST_COMMAND,
    $isListNode,
    ListNode,
} from '@lexical/list';
import { INSERT_TABLE_COMMAND } from '@lexical/table';
import { TOGGLE_LINK_COMMAND } from '@lexical/link';
import { $createCodeNode, $isCodeNode } from '@lexical/code';
import { $isQuoteNode } from '@lexical/rich-text';
import { $createHorizontalRuleNode } from './nodes/HorizontalRuleNode';
import { $insertNodeToNearestRoot } from '@lexical/utils';

// Импортируем константы
import {
    TEXT_FORMAT_COMMANDS,
    BLOCK_TYPE_COMMANDS,
    LIST_COMMANDS,
    SPECIAL_BLOCK_COMMANDS,
    HISTORY_COMMANDS,
    ALIGNMENT_COMMANDS,
    EXTENSIBLE_COMMANDS,
    MARKDOWN_COMMANDS,
    DEFAULT_EDITOR_CONFIG,
    type FormatCommand,
    type EditorConfig,
} from './constants';

import styles from './EditorToolbar.module.css';

// Импортируем трансформеры для Markdown напрямую
import { TRANSFORMERS } from '@lexical/markdown';
import { TABLE } from './transformers/tableTransformer';

const MARKDOWN_TRANSFORMERS = [...TRANSFORMERS, TABLE];

type BlockType = 'paragraph' | 'h1' | 'h2' | 'h3' | 'quote' | 'bullet' | 'number' | 'check' | 'codeBlock';

/**
 * Определяет тип текущего блока на основе Lexical nodes
 */
function detectBlockType(editor: ReturnType<typeof useLexicalComposerContext>[0]): BlockType {
    let blockType: BlockType = 'paragraph';
    
    editor.getEditorState().read(() => {
        const selection = $getSelection();
        if (!$isRangeSelection(selection)) return;
        
        const nodes = selection.getNodes();
        
        if (nodes.length === 0) return;
        
        // Проверяем первый узел и его родителей
        const firstNode = nodes[0];
        let parent = firstNode.getParent();
        
        // Проходим вверх по дереву в поисках известного типа блока
        while (parent) {
            if ($isHeadingNode(parent)) {
                const tag = parent.getTag();
                if (tag === 'h1') blockType = 'h1';
                else if (tag === 'h2') blockType = 'h2';
                else if (tag === 'h3') blockType = 'h3';
                return;
            } else if ($isQuoteNode(parent)) {
                blockType = 'quote';
                return;
            } else if ($isCodeNode(parent)) {
                blockType = 'codeBlock';
                return;
            } else if ($isListNode(parent)) {
                const listType = parent.getListType();
                if (listType === 'bullet') blockType = 'bullet';
                else if (listType === 'number') blockType = 'number';
                else if (listType === 'check') blockType = 'check';
                return;
            }
            parent = parent.getParent();
        }
    });
    
    return blockType;
}

/**
 * Кнопка в тулбаре
 */
const ToolbarButton: FC<{
    onClick: () => void;
    active?: boolean;
    disabled?: boolean;
    command: FormatCommand;
}> = ({ onClick, active, disabled, command }) => {
    const Icon = command.icon;
    return (
        <button
            type="button"
            onClick={onClick}
            disabled={disabled}
            title={`${command.label}${command.shortcut ? ` (${command.shortcut})` : ''}`}
            className={`${styles.toolbarButton} ${active ? styles.active : ''} ${disabled ? styles.disabled : ''}`}
            aria-label={command.label}
            aria-pressed={active}
        >
            <Icon size={16} />
        </button>
    );
};

/**
 * Разделитель в тулбаре
 */
const ToolbarSeparator: FC = () => <div className={styles.separator} role="separator" />;

/**
 * Опция в dropdown меню
 */
interface DropdownOption {
    type: string;
    command: FormatCommand;
    group: 'blocks' | 'lists' | 'special';
}

/**
 * Расширенный dropdown для выбора типа блока с keyboard navigation
 */
const BlockTypeDropdown: FC<{
    onSelect: (type: string) => void;
    currentBlock: BlockType;
    disabled?: boolean;
}> = ({ onSelect, currentBlock, disabled }) => {
    const [isOpen, setIsOpen] = useState(false);
    const [focusedIndex, setFocusedIndex] = useState(-1);
    const dropdownRef = useRef<HTMLDivElement>(null);
    const menuRef = useRef<HTMLDivElement>(null);
    const buttonRef = useRef<HTMLButtonElement>(null);

    // Группировка опций (только блоки и специальные блоки, без списков)
    const blockOptions: DropdownOption[] = [
        { type: 'paragraph', command: BLOCK_TYPE_COMMANDS.paragraph, group: 'blocks' },
        { type: 'h1', command: BLOCK_TYPE_COMMANDS.h1, group: 'blocks' },
        { type: 'h2', command: BLOCK_TYPE_COMMANDS.h2, group: 'blocks' },
        { type: 'h3', command: BLOCK_TYPE_COMMANDS.h3, group: 'blocks' },
    ];

    const specialOptions: DropdownOption[] = [
        { type: 'quote', command: SPECIAL_BLOCK_COMMANDS.quote, group: 'special' },
        { type: 'codeBlock', command: SPECIAL_BLOCK_COMMANDS.codeBlock, group: 'special' },
    ];

    const allOptions = [...blockOptions, ...specialOptions];

    const currentOption = allOptions.find(o => o.type === currentBlock);
    const currentLabel = currentOption?.command.label || 'Обычный текст';
    const CurrentIcon = currentOption?.command.icon || BLOCK_TYPE_COMMANDS.paragraph.icon;

    // Закрытие при клике вне dropdown
    useEffect(() => {
        const handleClickOutside = (event: MouseEvent) => {
            if (dropdownRef.current && !dropdownRef.current.contains(event.target as Node)) {
                setIsOpen(false);
                setFocusedIndex(-1);
            }
        };

        if (isOpen) {
            document.addEventListener('mousedown', handleClickOutside);
        }

        return () => {
            document.removeEventListener('mousedown', handleClickOutside);
        };
    }, [isOpen]);

    // Keyboard navigation
    useEffect(() => {
        if (!isOpen) return;

        const handleKeyDown = (event: KeyboardEvent) => {
            switch (event.key) {
                case 'ArrowDown':
                    event.preventDefault();
                    setFocusedIndex(prev => 
                        prev < allOptions.length - 1 ? prev + 1 : 0
                    );
                    break;
                case 'ArrowUp':
                    event.preventDefault();
                    setFocusedIndex(prev => 
                        prev > 0 ? prev - 1 : allOptions.length - 1
                    );
                    break;
                case 'Enter':
                case ' ':
                    event.preventDefault();
                    if (focusedIndex >= 0 && focusedIndex < allOptions.length) {
                        onSelect(allOptions[focusedIndex].type);
                        setIsOpen(false);
                        setFocusedIndex(-1);
                        buttonRef.current?.focus();
                    }
                    break;
                case 'Escape':
                    event.preventDefault();
                    setIsOpen(false);
                    setFocusedIndex(-1);
                    buttonRef.current?.focus();
                    break;
                case 'Home':
                    event.preventDefault();
                    setFocusedIndex(0);
                    break;
                case 'End':
                    event.preventDefault();
                    setFocusedIndex(allOptions.length - 1);
                    break;
            }
        };

        document.addEventListener('keydown', handleKeyDown);
        return () => document.removeEventListener('keydown', handleKeyDown);
    }, [isOpen, focusedIndex, allOptions, onSelect]);

    // Scroll to focused item
    useEffect(() => {
        if (focusedIndex >= 0 && menuRef.current) {
            const items = menuRef.current.querySelectorAll('[role="menuitem"]');
            if (items[focusedIndex]) {
                (items[focusedIndex] as HTMLElement).scrollIntoView({ block: 'nearest' });
            }
        }
    }, [focusedIndex]);

    const handleSelect = (type: string) => {
        onSelect(type);
        setIsOpen(false);
        setFocusedIndex(-1);
    };

    const renderOption = (option: DropdownOption, index: number) => {
        const Icon = option.command.icon;
        const isActive = currentBlock === option.type;
        const isFocused = focusedIndex === index;

        return (
            <button
                key={option.type}
                type="button"
                role="menuitem"
                tabIndex={isFocused ? 0 : -1}
                onClick={() => handleSelect(option.type)}
                onMouseEnter={() => setFocusedIndex(index)}
                className={`${styles.dropdownItem} ${isActive ? styles.active : ''} ${isFocused ? styles.focused : ''}`}
                aria-selected={isActive}
            >
                <span className={styles.dropdownIcon}>
                    <Icon size={16} />
                </span>
                <span className={styles.dropdownLabel}>{option.command.label}</span>
                {option.command.shortcut && (
                    <span className={styles.dropdownShortcut}>{option.command.shortcut}</span>
                )}
            </button>
        );
    };

    return (
        <div className={styles.dropdown} ref={dropdownRef}>
            <button
                ref={buttonRef}
                type="button"
                onClick={() => !disabled && setIsOpen(!isOpen)}
                disabled={disabled}
                className={`${styles.dropdownButton} ${disabled ? styles.disabled : ''}`}
                aria-haspopup="listbox"
                aria-expanded={isOpen}
                aria-label="Выбрать тип блока"
            >
                <CurrentIcon size={16} />
                <span className={styles.dropdownButtonText}>{currentLabel}</span>
                <span className={styles.dropdownArrow}>▼</span>
            </button>
            {isOpen && (
                <div 
                    ref={menuRef}
                    className={styles.dropdownMenu} 
                    role="menu"
                    aria-label="Типы блоков"
                >
                    {allOptions.map((opt, i) => renderOption(opt, i))}
                </div>
            )}
        </div>
    );
};

/**
 * Свойства для тулбара
 */
interface EditorToolbarProps {
    /** Конфигурация редактора */
    config?: EditorConfig;
    /** Callback при изменении блока */
    onBlockChange?: (blockType: BlockType) => void;
}

/**
 * Основной компонент тулбара
 */
const EditorToolbar: FC<EditorToolbarProps> = ({ 
    config = DEFAULT_EDITOR_CONFIG,
    onBlockChange,
}) => {
    const [editor] = useLexicalComposerContext();
    
    // Состояния форматирования
    const [isBold, setIsBold] = useState(false);
    const [isItalic, setIsItalic] = useState(false);
    const [isUnderline, setIsUnderline] = useState(false);
    const [isStrikethrough, setIsStrikethrough] = useState(false);
    const [isCode, setIsCode] = useState(false);
    const [currentBlock, setCurrentBlock] = useState<BlockType>('paragraph');
    
    // Состояние для отключения кнопок (когда нет выделения)
    const [hasSelection, setHasSelection] = useState(true);
    
    // Состояние для undo/redo
    const [canUndo, setCanUndo] = useState(false);
    const [canRedo, setCanRedo] = useState(false);

    // Получаем включённые расширения из конфига
    const enabledExtensions = useMemo(() => {
        return config.enabledExtensions.filter(key => 
            EXTENSIBLE_COMMANDS[key]?.enabled !== false
        );
    }, [config]);

    // Обновление состояния форматирования и контекста
    const updateFormatState = useCallback(() => {
        editor.getEditorState().read(() => {
            const selection = $getSelection();
            if (!$isRangeSelection(selection)) {
                setHasSelection(false);
                return;
            }
            
            setHasSelection(true);
            setIsBold(selection.hasFormat('bold'));
            setIsItalic(selection.hasFormat('italic'));
            setIsUnderline(selection.hasFormat('underline'));
            setIsStrikethrough(selection.hasFormat('strikethrough'));
            setIsCode(selection.hasFormat('code'));
            
            // Определяем тип текущего блока
            const blockType = detectBlockType(editor);
            setCurrentBlock(blockType);
            onBlockChange?.(blockType);
        });
        
        // Проверяем возможность undo/redo
        setCanUndo(editor.hasNodes(editor.getEditorState().read(() => [])));
    }, [editor, onBlockChange]);

    // Регистрация слушателя изменений
    React.useEffect(() => {
        const removeListener = editor.registerUpdateListener(() => {
            updateFormatState();
        });
        return () => removeListener();
    }, [editor, updateFormatState]);

    // Форматирование текста
    const formatText = useCallback((format: 'bold' | 'italic' | 'underline' | 'strikethrough' | 'code') => {
        editor.update(() => {
            const selection = $getSelection();
            if ($isRangeSelection(selection)) {
                selection.formatText(format);
            }
        });
    }, [editor]);

    // Установка типа блока (универсальная)
    const handleBlockSelect = useCallback((type: string) => {
        editor.update(() => {
            const selection = $getSelection();
            if (!$isRangeSelection(selection)) return;

            // Блоки (paragraph, h1-h3)
            if (type === 'paragraph') {
                $setBlocksType(selection, () => $createParagraphNode());
            } else if (type.startsWith('h') && BLOCK_TYPE_COMMANDS[type]?.headingTag) {
                const headingTag = BLOCK_TYPE_COMMANDS[type].headingTag!;
                $setBlocksType(selection, () => $createHeadingNode(headingTag));
            }
            // Цитата
            else if (type === 'quote') {
                $setBlocksType(selection, () => $createQuoteNode());
            }
            // Code block
            else if (type === 'codeBlock') {
                $setBlocksType(selection, () => $createCodeNode());
            }

            setCurrentBlock(type as BlockType);
            onBlockChange?.(type as BlockType);
        });

        // Списки обрабатываем через команды
        if (type === 'bullet') {
            editor.dispatchCommand(INSERT_UNORDERED_LIST_COMMAND, undefined);
        } else if (type === 'number') {
            editor.dispatchCommand(INSERT_ORDERED_LIST_COMMAND, undefined);
        } else if (type === 'check') {
            editor.dispatchCommand(INSERT_CHECK_LIST_COMMAND, undefined);
        }
    }, [editor, onBlockChange]);

    // Вставка ссылки
    const insertLink = useCallback(() => {
        const url = prompt('Введите URL:', 'https://');
        if (url) {
            editor.dispatchCommand(TOGGLE_LINK_COMMAND, { url, target: '_blank' });
        }
    }, [editor]);

    // Вставка горизонтальной линии
    const insertHorizontalRule = useCallback(() => {
        editor.update(() => {
            const hr = $createHorizontalRuleNode();
            $insertNodeToNearestRoot(hr);
        });
    }, [editor]);

    // Вставка таблицы
    const insertTable = useCallback(() => {
        const rows = prompt('Количество строк:', '3');
        const cols = prompt('Количество столбцов:', '3');

        if (rows && cols) {
            editor.dispatchCommand(INSERT_TABLE_COMMAND, {
                columns: parseInt(cols, 10),
                rows: parseInt(rows, 10),
                includeHeaders: true,
            });
        }
    }, [editor]);

    // Выравнивание
    const setAlignment = useCallback((alignment: 'left' | 'center' | 'right' | 'justify') => {
        editor.dispatchCommand(FORMAT_ELEMENT_COMMAND, alignment);
    }, [editor]);

    // Undo/Redo
    const handleUndo = useCallback(() => {
        editor.dispatchCommand(UNDO_COMMAND, undefined);
    }, [editor]);

    const handleRedo = useCallback(() => {
        editor.dispatchCommand(REDO_COMMAND, undefined);
    }, [editor]);

    // Конвертация Markdown
    const handleMarkdownToggle = useCallback(() => {
        editor.update(() => {
            const root = $getRoot();
            const firstChild = root.getFirstChild();
            
            // Если первый блок - это CodeNode с языком markdown, конвертируем в Rich Text
            if ($isCodeNode(firstChild) && firstChild.getLanguage() === 'markdown') {
                $convertFromMarkdownString(
                    firstChild.getTextContent(),
                    MARKDOWN_TRANSFORMERS,
                );
            } else {
                // Иначе конвертируем всё в Markdown (CodeNode)
                const markdown = $convertToMarkdownString(MARKDOWN_TRANSFORMERS);
                const codeNode = $createCodeNode('markdown');
                codeNode.append($createTextNode(markdown));
                root.clear().append(codeNode);
                if (markdown.length === 0) {
                    codeNode.select();
                }
            }
        });
    }, [editor]);

    return (
        <div className={styles.toolbar} role="toolbar" aria-label="Панель форматирования">
            {/* Выбор типа блока */}
            <BlockTypeDropdown 
                onSelect={handleBlockSelect} 
                currentBlock={currentBlock}
                disabled={!hasSelection}
            />

            <ToolbarSeparator />

            {/* Форматирование текста */}
            <ToolbarButton
                onClick={() => formatText('bold')}
                active={isBold}
                disabled={!hasSelection}
                command={TEXT_FORMAT_COMMANDS.bold}
            />
            <ToolbarButton
                onClick={() => formatText('italic')}
                active={isItalic}
                disabled={!hasSelection}
                command={TEXT_FORMAT_COMMANDS.italic}
            />
            <ToolbarButton
                onClick={() => formatText('underline')}
                active={isUnderline}
                disabled={!hasSelection}
                command={TEXT_FORMAT_COMMANDS.underline}
            />
            <ToolbarButton
                onClick={() => formatText('strikethrough')}
                active={isStrikethrough}
                disabled={!hasSelection}
                command={TEXT_FORMAT_COMMANDS.strikethrough}
            />
            <ToolbarButton
                onClick={() => formatText('code')}
                active={isCode}
                disabled={!hasSelection}
                command={TEXT_FORMAT_COMMANDS.code}
            />

            <ToolbarSeparator />

            {/* Списки */}
            <ToolbarButton
                onClick={() => handleBlockSelect('bullet')}
                active={currentBlock === 'bullet'}
                disabled={!hasSelection}
                command={LIST_COMMANDS.bullet}
            />
            <ToolbarButton
                onClick={() => handleBlockSelect('number')}
                active={currentBlock === 'number'}
                disabled={!hasSelection}
                command={LIST_COMMANDS.number}
            />
            <ToolbarButton
                onClick={() => handleBlockSelect('check')}
                active={currentBlock === 'check'}
                disabled={!hasSelection}
                command={LIST_COMMANDS.check}
            />

            <ToolbarSeparator />

            {/* Вставка */}
            <ToolbarButton
                onClick={insertLink}
                disabled={!hasSelection}
                command={SPECIAL_BLOCK_COMMANDS.link}
            />
            <ToolbarButton
                onClick={insertTable}
                command={SPECIAL_BLOCK_COMMANDS.table}
            />
            <ToolbarButton
                onClick={insertHorizontalRule}
                command={SPECIAL_BLOCK_COMMANDS.divider}
            />

            <ToolbarSeparator />

            {/* Выравнивание */}
            <ToolbarButton
                onClick={() => setAlignment('left')}
                disabled={!hasSelection}
                command={ALIGNMENT_COMMANDS.left}
            />
            <ToolbarButton
                onClick={() => setAlignment('center')}
                disabled={!hasSelection}
                command={ALIGNMENT_COMMANDS.center}
            />
            <ToolbarButton
                onClick={() => setAlignment('right')}
                disabled={!hasSelection}
                command={ALIGNMENT_COMMANDS.right}
            />
            <ToolbarButton
                onClick={() => setAlignment('justify')}
                disabled={!hasSelection}
                command={ALIGNMENT_COMMANDS.justify}
            />

            <ToolbarSeparator />

            {/* История (Undo/Redo) */}
            <ToolbarButton
                onClick={handleUndo}
                disabled={!canUndo}
                command={HISTORY_COMMANDS.undo}
            />
            <ToolbarButton
                onClick={handleRedo}
                disabled={!canRedo}
                command={HISTORY_COMMANDS.redo}
            />

            <ToolbarSeparator />

            {/* Markdown конвертация */}
            <ToolbarButton
                onClick={handleMarkdownToggle}
                command={MARKDOWN_COMMANDS.convertFromMarkdown}
            />
        </div>
    );
};

export default EditorToolbar;