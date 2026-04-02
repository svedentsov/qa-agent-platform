/**
 * Component Picker Plugin - быстрый доступ к командам через "/"
 */
import { useLexicalComposerContext } from '@lexical/react/LexicalComposerContext';
import {
  LexicalTypeaheadMenuPlugin,
  MenuOption,
  useBasicTypeaheadTriggerMatch,
} from '@lexical/react/LexicalTypeaheadMenuPlugin';
import { useCallback, useMemo } from 'react';
import { createPortal } from 'react-dom';
import {
  $getSelection,
  $isRangeSelection,
  $createParagraphNode,
  TextNode,
} from 'lexical';
import { $createHeadingNode } from '@lexical/rich-text';
import { $createQuoteNode } from '@lexical/rich-text';
import { $setBlocksType } from '@lexical/selection';
import {
  INSERT_UNORDERED_LIST_COMMAND,
  INSERT_ORDERED_LIST_COMMAND,
  INSERT_CHECK_LIST_COMMAND,
} from '@lexical/list';
import { INSERT_TABLE_COMMAND } from '@lexical/table';
import { TOGGLE_LINK_COMMAND } from '@lexical/link';
import { INSERT_CODE_BLOCK_COMMAND } from './CodeHighlightPlugin';
import styles from './ComponentPickerPlugin.module.css';

// Импортируем константы
import {
  BLOCK_TYPE_COMMANDS,
  LIST_COMMANDS,
  SPECIAL_BLOCK_COMMANDS,
  type FormatCommand,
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
    this.onSelect = options.onSelect;
  }
}

/**
 * Пункт меню
 */
function ComponentPickerMenuItem({
  index,
  isSelected,
  onClick,
  onMouseEnter,
  option,
}: {
  index: number;
  isSelected: boolean;
  onClick: () => void;
  onMouseEnter: () => void;
  option: ComponentPickerOption;
}) {
  let className = styles.item;
  if (isSelected) {
    className += ` ${styles.selected}`;
  }

  return (
    <li
      key={option.key}
      tabIndex={-1}
      className={className}
      ref={option.setRefElement}
      role="option"
      aria-selected={isSelected}
      id={`typeahead-item-${index}`}
      onMouseEnter={onMouseEnter}
      onClick={onClick}
    >
      <span className={styles.icon}>{option.icon}</span>
      <span className={styles.text}>{option.title}</span>
      {option.keyboardShortcut && (
        <span className={styles.shortcut}>{option.keyboardShortcut}</span>
      )}
    </li>
  );
}

/**
 * Получить базовые опции для меню
 */
function getBaseOptions(editor: ReturnType<typeof useLexicalComposerContext>[0]) {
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
        onSelect = () => {
          const rows = prompt('Количество строк:', '3');
          const cols = prompt('Количество столбцов:', '3');
          if (rows && cols) {
            editor.dispatchCommand(INSERT_TABLE_COMMAND, {
              columns: parseInt(cols, 10),
              rows: parseInt(rows, 10),
              includeHeaders: true,
            });
          }
        };
        break;
      case 'link':
        onSelect = () => {
          const url = prompt('Введите URL:', 'https://');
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
export function ComponentPickerPlugin(): JSX.Element {
  const [editor] = useLexicalComposerContext();

  const checkForTriggerMatch = useBasicTypeaheadTriggerMatch('/', {
    allowWhitespace: true,
    minLength: 0,
  });

  const options = useMemo(() => {
    return getBaseOptions(editor);
  }, [editor]);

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

  return (
    <LexicalTypeaheadMenuPlugin<ComponentPickerOption>
      onQueryChange={() => {}}
      onSelectOption={onSelectOption}
      triggerFn={checkForTriggerMatch}
      options={options}
      menuRenderFn={(
        anchorElementRef,
        {selectedIndex, selectOptionAndCleanUp, setHighlightedIndex},
      ) => {
        if (!anchorElementRef.current || !options.length) {
          return null;
        }
        
        // Получаем позицию якорного элемента для позиционирования меню
        const anchorRect = anchorElementRef.current.getBoundingClientRect();
        const menuStyle: React.CSSProperties = {
          position: 'fixed',
          left: anchorRect.left,
          top: anchorRect.bottom + 4,
          minWidth: 200,
          maxWidth: 320,
        };
        
        return createPortal(
          <div className={styles.menu} style={menuStyle}>
            <ul>
              {options.map((option, i: number) => (
                <ComponentPickerMenuItem
                  index={i}
                  isSelected={selectedIndex === i}
                  onClick={() => {
                    setHighlightedIndex(i);
                    selectOptionAndCleanUp(option);
                  }}
                  onMouseEnter={() => {
                    setHighlightedIndex(i);
                  }}
                  key={option.key}
                  option={option}
                />
              ))}
            </ul>
          </div>,
          document.body,
        );
      }}
    />
  );
}

export default ComponentPickerPlugin;