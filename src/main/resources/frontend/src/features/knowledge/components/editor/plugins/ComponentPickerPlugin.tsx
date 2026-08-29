/**
 * Component Picker Plugin - быстрый доступ к командам через "/"
 * Рефакторинг в стиле lexical-playground
 */
import { useLexicalComposerContext } from '@lexical/react/LexicalComposerContext';
import {
  LexicalTypeaheadMenuPlugin,
  MenuOption,
  useBasicTypeaheadTriggerMatch,
} from '@lexical/react/LexicalTypeaheadMenuPlugin';
import { createPortal } from 'react-dom';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { promptAction } from '@/components/confirmation/confirmAction';
import {
  $getSelection,
  $isRangeSelection,
  $createParagraphNode,
  KEY_ESCAPE_COMMAND,
  TextNode,
  LexicalEditor,
} from 'lexical';
import { $createHeadingNode, $createQuoteNode } from '@lexical/rich-text';
import { $setBlocksType } from '@lexical/selection';
import {
  INSERT_UNORDERED_LIST_COMMAND,
  INSERT_ORDERED_LIST_COMMAND,
  INSERT_CHECK_LIST_COMMAND,
} from '@lexical/list';
import { INSERT_TABLE_COMMAND } from '@lexical/table';
import { TOGGLE_LINK_COMMAND } from '@lexical/link';
import { INSERT_CODE_BLOCK_COMMAND } from './CodeHighlightPlugin';

// Импортируем константы
import {
  BLOCK_TYPE_COMMANDS,
  LIST_COMMANDS,
  SPECIAL_BLOCK_COMMANDS,
} from '../constants';

/**
 * Опция для выбора в меню
 */
export class ComponentPickerOption extends MenuOption {
  title: string;
  icon: JSX.Element;
  keywords: string[];
  keyboardShortcut?: string;
  onSelect: (queryString: string) => void;

  constructor(
    title: string,
    options: {
      icon: JSX.Element;
      keywords?: string[];
      keyboardShortcut?: string;
      onSelect: (queryString: string) => void;
    },
  ) {
    super(title);
    this.title = title;
    this.icon = options.icon;
    this.keywords = options.keywords || [];
    this.keyboardShortcut = options.keyboardShortcut;
    this.onSelect = options.onSelect.bind(this);
  }
}

/**
 * Получить базовые опции для меню
 */
function getBaseOptions(editor: LexicalEditor): ComponentPickerOption[] {
  const options: ComponentPickerOption[] = [];

  // Добавляем блоки (заголовки, параграф)
  Object.entries(BLOCK_TYPE_COMMANDS).forEach(([key, command]) => {
    const Icon = command.icon;
    options.push(new ComponentPickerOption(command.label, {
      icon: <Icon size={16} />,
      keywords: command.keywords,
      keyboardShortcut: command.markdownShortcut,
      onSelect: () =>
        editor.update(() => {
          const selection = $getSelection();
          if ($isRangeSelection(selection)) {
            if (command.headingTag) {
              $setBlocksType(selection, () => $createHeadingNode(command.headingTag!));
            } else {
              $setBlocksType(selection, () => $createParagraphNode());
            }
          }
        }),
    }));
  });

  // Добавляем списки
  Object.entries(LIST_COMMANDS).forEach(([key, command]) => {
    const Icon = command.icon;
    const listCommand = key === 'bullet' 
      ? INSERT_UNORDERED_LIST_COMMAND 
      : key === 'number' 
        ? INSERT_ORDERED_LIST_COMMAND 
        : INSERT_CHECK_LIST_COMMAND;

    options.push(new ComponentPickerOption(command.label, {
      icon: <Icon size={16} />,
      keywords: command.keywords,
      keyboardShortcut: command.markdownShortcut,
      onSelect: () => editor.dispatchCommand(listCommand, undefined),
    }));
  });

  // Добавляем специальные блоки
  Object.entries(SPECIAL_BLOCK_COMMANDS).forEach(([key, command]) => {
    const Icon = command.icon;
    
    let onSelect: (queryString: string) => void;

    switch (key) {
      case 'quote':
        onSelect = () =>
          editor.update(() => {
            const selection = $getSelection();
            if ($isRangeSelection(selection)) {
              $setBlocksType(selection, () => $createQuoteNode());
            }
          });
        break;
      case 'codeBlock':
        onSelect = () => editor.dispatchCommand(INSERT_CODE_BLOCK_COMMAND, 'plaintext');
        break;
      case 'divider':
        onSelect = () =>
          editor.update(() => {
            const selection = $getSelection();
            if ($isRangeSelection(selection)) {
              selection.insertRawText('\n---\n');
            }
          });
        break;
      case 'table':
        onSelect = async () => {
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
        };
        break;
      case 'link':
        onSelect = async () => {
          const url = await promptAction({
            title: 'Вставить ссылку',
            inputLabel: 'URL',
            defaultValue: 'https://',
            confirmLabel: 'Вставить',
          });
          if (url) {
            editor.dispatchCommand(TOGGLE_LINK_COMMAND, { url, target: '_blank' });
          }
        };
        break;
      default:
        return;
    }

    options.push(new ComponentPickerOption(command.label, {
      icon: <Icon size={16} />,
      keywords: command.keywords,
      keyboardShortcut: command.markdownShortcut,
      onSelect,
    }));
  });

  return options;
}

/**
 * Component Picker Plugin
 */
export default function ComponentPickerPlugin(): JSX.Element {
  const [editor] = useLexicalComposerContext();
  const [queryString, setQueryString] = useState<string | null>(null);
  const [isOpen, setIsOpen] = useState(false);
  const popoverRef = useRef<HTMLDivElement>(null);

  const checkForTriggerMatch = useBasicTypeaheadTriggerMatch('/', {
    minLength: 0,
  });

  const options = useMemo(() => {
    const baseOptions = getBaseOptions(editor);

    if (!queryString) {
      return baseOptions;
    }

    const regex = new RegExp(queryString, 'i');

    return baseOptions.filter(
      (option) =>
        regex.test(option.title) ||
        option.keywords.some((keyword) => regex.test(keyword)),
    );
  }, [editor, queryString]);

  const onSelectOption = useCallback(
    (
      selectedOption: ComponentPickerOption,
      nodeToRemove: TextNode | null,
      closeMenu: () => void,
      matchingString: string,
    ) => {
      editor.update(() => {
        nodeToRemove?.remove();
        selectedOption.onSelect(matchingString);
        closeMenu();
      });
    },
    [editor],
  );

  useEffect(() => {
    if (!isOpen) return undefined;

    const closeOnScroll = (event: Event) => {
      const target = event.target;
      if (target instanceof Node && popoverRef.current?.contains(target)) {
        return;
      }

      editor.dispatchCommand(
        KEY_ESCAPE_COMMAND,
        new KeyboardEvent('keydown', { key: 'Escape' }),
      );
    };

    document.addEventListener('scroll', closeOnScroll, true);
    return () => document.removeEventListener('scroll', closeOnScroll, true);
  }, [editor, isOpen]);

  return (
    <LexicalTypeaheadMenuPlugin<ComponentPickerOption>
      onQueryChange={setQueryString}
      onOpen={() => setIsOpen(true)}
      onClose={() => {
        setIsOpen(false);
        setQueryString(null);
      }}
      onSelectOption={onSelectOption}
      triggerFn={checkForTriggerMatch}
      options={options}
      menuRenderFn={(
        anchorElementRef,
        { selectedIndex, selectOptionAndCleanUp, setHighlightedIndex },
      ) =>
        anchorElementRef.current && options.length
          ? createPortal(
              <div ref={popoverRef} className="typeahead-popover">
                <ul>
                  {options.map((option, index) => (
                    <li
                      key={option.key}
                      tabIndex={-1}
                      className={selectedIndex === index ? 'item selected' : 'item'}
                      ref={option.setRefElement}
                      role="option"
                      aria-selected={selectedIndex === index}
                      id={'typeahead-item-' + index}
                      onMouseEnter={() => setHighlightedIndex(index)}
                      onClick={() => selectOptionAndCleanUp(option)}
                    >
                      <span className="icon">{option.icon}</span>
                      <span className="text">{option.title}</span>
                    </li>
                  ))}
                </ul>
              </div>,
              anchorElementRef.current,
            )
          : null
      }
    />
  );
}

export { ComponentPickerPlugin };
