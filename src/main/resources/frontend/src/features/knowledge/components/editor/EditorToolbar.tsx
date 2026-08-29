/**
 * Тулбар для редактора с кнопками форматирования
 * Унифицированный дизайн с группировкой, shortcuts и расширяемостью
 * 
 * Функции:
 * - Keyboard navigation в dropdown (стрелки, Enter, Escape)
 * - Контекстная адаптация (определение текущего блока)
 * - Динамическое включение/отключение кнопок
 */
import React, {
    FC,
    useCallback,
    useEffect,
    useId,
    useLayoutEffect,
    useRef,
    useState,
} from 'react';
import { createPortal } from 'react-dom';
import { promptAction } from '@/components/confirmation/confirmAction';
import { FileCode2 } from 'lucide-react';
import { useLexicalComposerContext } from '@lexical/react/LexicalComposerContext';
import {
    $getSelection,
    $isRangeSelection,
    UNDO_COMMAND,
    REDO_COMMAND,
    CAN_UNDO_COMMAND,
    CAN_REDO_COMMAND,
    COMMAND_PRIORITY_LOW,
    $createParagraphNode,
    FORMAT_ELEMENT_COMMAND,
    $setSelection,
    type RangeSelection,
} from 'lexical';
import { $createHeadingNode, $createQuoteNode, $isHeadingNode } from '@lexical/rich-text';
import { $setBlocksType } from '@lexical/selection';
import {
    INSERT_ORDERED_LIST_COMMAND,
    INSERT_UNORDERED_LIST_COMMAND,
    INSERT_CHECK_LIST_COMMAND,
    $isListNode,
} from '@lexical/list';
import { INSERT_TABLE_COMMAND } from '@lexical/table';
import { TOGGLE_LINK_COMMAND } from '@lexical/link';
import { $createCodeNode, $isCodeNode } from '@lexical/code';
import { $isQuoteNode } from '@lexical/rich-text';
import { $createHorizontalRuleNode } from './nodes/HorizontalRuleNode';
import { $insertNodeToNearestRoot, mergeRegister } from '@lexical/utils';

// Импортируем константы
import {
    TEXT_FORMAT_COMMANDS,
    BLOCK_TYPE_COMMANDS,
    LIST_COMMANDS,
    SPECIAL_BLOCK_COMMANDS,
    HISTORY_COMMANDS,
    ALIGNMENT_COMMANDS,
    type FormatCommand,
    type EditorConfig,
} from './constants';

import styles from './EditorToolbar.module.css';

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
            onMouseDown={(event) => event.preventDefault()}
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
    onBeforeOpen: () => void;
    currentBlock: BlockType;
    disabled?: boolean;
}> = ({ onSelect, onBeforeOpen, currentBlock, disabled }) => {
    const [isOpen, setIsOpen] = useState(false);
    const [focusedIndex, setFocusedIndex] = useState(-1);
    const [menuPosition, setMenuPosition] = useState({ left: 8, top: 8, width: 220 });
    const dropdownRef = useRef<HTMLDivElement>(null);
    const menuRef = useRef<HTMLDivElement>(null);
    const buttonRef = useRef<HTMLButtonElement>(null);
    const menuId = useId();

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

    // Закрытие при клике вне dropdown
    useEffect(() => {
        const handleClickOutside = (event: MouseEvent) => {
            const target = event.target as Node;
            if (
                dropdownRef.current
                && !dropdownRef.current.contains(target)
                && !menuRef.current?.contains(target)
            ) {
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

    useLayoutEffect(() => {
        if (!isOpen) return undefined;

        const updatePosition = () => {
            const trigger = buttonRef.current;
            if (!trigger) return;

            const triggerRect = trigger.getBoundingClientRect();
            const menuWidth = Math.min(280, Math.max(160, window.innerWidth - 16));
            const menuHeight = menuRef.current?.offsetHeight ?? 202;
            const viewportInset = 8;
            const gap = 4;
            const left = Math.min(
                Math.max(triggerRect.left, viewportInset),
                Math.max(viewportInset, window.innerWidth - menuWidth - viewportInset),
            );
            const spaceBelow = window.innerHeight - triggerRect.bottom - viewportInset;
            const openAbove = spaceBelow < menuHeight + gap
                && triggerRect.top > spaceBelow;
            const top = openAbove
                ? Math.max(viewportInset, triggerRect.top - menuHeight - gap)
                : Math.min(
                    triggerRect.bottom + gap,
                    Math.max(viewportInset, window.innerHeight - menuHeight - viewportInset),
                );

            setMenuPosition({ left, top, width: menuWidth });
        };
        const closeOnScroll = () => {
            setIsOpen(false);
            setFocusedIndex(-1);
        };

        updatePosition();
        window.addEventListener('resize', updatePosition);
        document.addEventListener('scroll', closeOnScroll, true);

        return () => {
            window.removeEventListener('resize', updatePosition);
            document.removeEventListener('scroll', closeOnScroll, true);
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
                onMouseDown={(event) => event.preventDefault()}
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
                onMouseDown={(event) => {
                    event.preventDefault();
                    if (!disabled && !isOpen) onBeforeOpen();
                }}
                onKeyDown={(event) => {
                    if (
                        !disabled
                        && !isOpen
                        && (event.key === 'Enter' || event.key === ' ' || event.key === 'ArrowDown')
                    ) {
                        onBeforeOpen();
                    }
                }}
                onClick={() => !disabled && setIsOpen(!isOpen)}
                disabled={disabled}
                className={`${styles.dropdownButton} ${disabled ? styles.disabled : ''}`}
                aria-haspopup="menu"
                aria-expanded={isOpen}
                aria-controls={isOpen ? menuId : undefined}
                aria-label="Выбрать тип блока"
            >
                <span className={styles.dropdownButtonText}>{currentLabel}</span>
            </button>
            {isOpen && typeof document !== 'undefined' && createPortal(
                <div 
                    id={menuId}
                    ref={menuRef}
                    className={styles.dropdownMenu} 
                    role="menu"
                    aria-label="Типы блоков"
                    style={menuPosition}
                >
                    {allOptions.map((opt, i) => renderOption(opt, i))}
                </div>,
                document.body,
            )}
        </div>
    );
};

/**
 * Свойства для тулбара
 */
export type EditorToolbarDensity = 'default' | 'compact';

interface EditorToolbarProps {
    /** Конфигурация редактора */
    config?: EditorConfig;
    /** Callback при изменении блока */
    onBlockChange?: (blockType: BlockType) => void;
    /** Показывается ли панель raw Markdown */
    showRaw?: boolean;
    /** Переключение панели raw Markdown */
    onToggleRaw?: () => void;
    /** Плотность панели для компактных рабочих областей */
    density?: EditorToolbarDensity;
    /** Дополнительные прикладные действия */
    leadingActions?: React.ReactNode;
    /** Закрепить панель у верхней границы ближайшего scroll-контейнера */
    sticky?: boolean;
}

/**
 * Основной компонент тулбара
 */
const EditorToolbar: FC<EditorToolbarProps> = ({ 
    onBlockChange,
    showRaw = false,
    onToggleRaw,
    density = 'default',
    leadingActions,
    sticky = false,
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
    const blockSelectionRef = useRef<RangeSelection | null>(null);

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
    }, [editor, onBlockChange]);

    // Регистрация слушателя изменений
    React.useEffect(() => {
        return mergeRegister(
            editor.registerUpdateListener(() => {
                updateFormatState();
            }),
            editor.registerCommand(
                CAN_UNDO_COMMAND,
                (payload) => {
                    setCanUndo(payload);
                    return false;
                },
                COMMAND_PRIORITY_LOW,
            ),
            editor.registerCommand(
                CAN_REDO_COMMAND,
                (payload) => {
                    setCanRedo(payload);
                    return false;
                },
                COMMAND_PRIORITY_LOW,
            ),
        );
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

    const preserveBlockSelection = useCallback(() => {
        editor.getEditorState().read(() => {
            const selection = $getSelection();
            blockSelectionRef.current = $isRangeSelection(selection)
                ? selection.clone()
                : null;
        });
    }, [editor]);

    // Установка типа блока (универсальная)
    const handleBlockSelect = useCallback((type: string) => {
        editor.update(() => {
            if (blockSelectionRef.current) {
                $setSelection(blockSelectionRef.current);
            }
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
        blockSelectionRef.current = null;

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
    const insertLink = useCallback(async () => {
        const url = await promptAction({
            title: 'Вставить ссылку',
            inputLabel: 'URL',
            defaultValue: 'https://',
            confirmLabel: 'Вставить',
        });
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
    const insertTable = useCallback(async () => {
        const rows = await promptAction({
            title: 'Количество строк',
            defaultValue: '3',
        });
        if (rows === null) return;
        const cols = await promptAction({
            title: 'Количество столбцов',
            defaultValue: '3',
            confirmLabel: 'Вставить таблицу',
        });

        if (rows && cols) {
            editor.dispatchCommand(INSERT_TABLE_COMMAND, {
                columns: parseInt(cols, 10).toString(),
                rows: parseInt(rows, 10).toString(),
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

    return (
        <div
            className={styles.toolbar}
            role="toolbar"
            aria-label="Панель форматирования"
            data-density={density}
            data-sticky={sticky || undefined}
        >
            {/* Выбор типа блока */}
            <BlockTypeDropdown 
                onSelect={handleBlockSelect} 
                onBeforeOpen={preserveBlockSelection}
                currentBlock={currentBlock}
                disabled={!hasSelection}
            />

            {leadingActions && (
                <>
                    <ToolbarSeparator />
                    <div className={styles.toolbarActions}>
                        {leadingActions}
                    </div>
                </>
            )}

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

            {onToggleRaw && (
                <>
                    <ToolbarSeparator />
                    <button
                        type="button"
                        onClick={onToggleRaw}
                        title={showRaw ? 'Скрыть raw Markdown' : 'Показать raw Markdown'}
                        className={`${styles.toolbarButton} ${showRaw ? styles.active : ''}`}
                        aria-label={showRaw ? 'Скрыть raw Markdown' : 'Показать raw Markdown'}
                        aria-pressed={showRaw}
                    >
                        <FileCode2 size={16} />
                    </button>
                </>
            )}

        </div>
    );
};

export default EditorToolbar;
