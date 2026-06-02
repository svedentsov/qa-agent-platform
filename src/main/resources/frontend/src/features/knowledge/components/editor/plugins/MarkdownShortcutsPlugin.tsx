/**
 * Плагин Markdown shortcuts для быстрого форматирования
 * Поддерживает: #, ##, ###, -, *, 1., [], >, ```, ---
 */
import { useLexicalComposerContext } from '@lexical/react/LexicalComposerContext';
import { useEffect } from 'react';
import {
  $getSelection,
  $isRangeSelection,
  $createParagraphNode,
  $createTextNode,
  RootNode,
  TextNode,
  COMMAND_PRIORITY_LOW,
  KEY_SPACE_COMMAND,
  KEY_ENTER_COMMAND,
} from 'lexical';
import { $createHeadingNode, HeadingTagType } from '@lexical/rich-text';
import { $createQuoteNode } from '@lexical/rich-text';
import { $createListNode, $createListItemNode, ListNode } from '@lexical/list';
import { $createCodeNode } from '@lexical/code';
import { $setBlocksType } from '@lexical/selection';
import {
  INSERT_UNORDERED_LIST_COMMAND,
  INSERT_ORDERED_LIST_COMMAND,
  INSERT_CHECK_LIST_COMMAND,
} from '@lexical/list';
import { INSERT_CODE_BLOCK_COMMAND } from './CodeHighlightPlugin';
import { $createHorizontalRuleNode } from '../nodes/HorizontalRuleNode';
import { $insertNodeToNearestRoot } from '@lexical/utils';

// Регулярные выражения для определения шорткатов
const HEADING_REGEX = /^(#{1,6})\s$/;
const UNORDERED_LIST_REGEX = /^[-*]\s$/;
const ORDERED_LIST_REGEX = /^(\d+)\.\s$/;
const CHECK_LIST_REGEX = /^\[\]\s$/;
const QUOTE_REGEX = /^>\s$/;
const CODE_BLOCK_REGEX = /^```\s*$/;
const HORIZONTAL_RULE_REGEX = /^---\s$/;

/**
 * Плагин Markdown shortcuts
 */
export function MarkdownShortcutsPlugin(): null {
  const [editor] = useLexicalComposerContext();

  useEffect(() => {
    // Обработка пробела для триггера шорткатов
    const removeSpaceListener = editor.registerCommand(
      KEY_SPACE_COMMAND,
      () => {
        const selection = $getSelection();
        if (!$isRangeSelection(selection)) return false;

        const anchor = selection.anchor;
        const node = anchor.getNode();

    if (!(node instanceof TextNode) || !node.isSimpleText()) {
      return false;
    }
        
        const textContent = node.getTextContent();
        const textOffset = anchor.offset;
        
        // Получаем текст до курсора
        const textBeforeCursor = textContent.slice(0, textOffset);
        
        // Проверяем заголовки
        const headingMatch = textBeforeCursor.match(HEADING_REGEX);
        if (headingMatch) {
          const level = headingMatch[1].length as 1 | 2 | 3 | 4 | 5 | 6;
          if (level >= 1 && level <= 6) {
            editor.update(() => {
              // Удаляем текст с шорткатом
              node.setTextContent(textContent.slice(textOffset));
              // Создаём заголовок
              $setBlocksType(selection, () => $createHeadingNode(`h${level}` as HeadingTagType));
            });
            return true;
          }
        }
        
        // Проверяем маркированный список
        if (UNORDERED_LIST_REGEX.test(textBeforeCursor)) {
          editor.update(() => {
            node.setTextContent(textContent.slice(textOffset));
            editor.dispatchCommand(INSERT_UNORDERED_LIST_COMMAND, undefined);
          });
          return true;
        }
        
        // Проверяем нумерованный список
        if (ORDERED_LIST_REGEX.test(textBeforeCursor)) {
          editor.update(() => {
            node.setTextContent(textContent.slice(textOffset));
            editor.dispatchCommand(INSERT_ORDERED_LIST_COMMAND, undefined);
          });
          return true;
        }
        
        // Проверяем чек-лист
        if (CHECK_LIST_REGEX.test(textBeforeCursor)) {
          editor.update(() => {
            node.setTextContent(textContent.slice(textOffset));
            editor.dispatchCommand(INSERT_CHECK_LIST_COMMAND, undefined);
          });
          return true;
        }
        
        // Проверяем цитату
        if (QUOTE_REGEX.test(textBeforeCursor)) {
          editor.update(() => {
            node.setTextContent(textContent.slice(textOffset));
            $setBlocksType(selection, () => $createQuoteNode());
          });
          return true;
        }
        
        // Проверяем блок кода
        if (CODE_BLOCK_REGEX.test(textBeforeCursor)) {
          editor.update(() => {
            node.setTextContent(textContent.slice(textOffset));
            editor.dispatchCommand(INSERT_CODE_BLOCK_COMMAND, 'plaintext');
          });
          return true;
        }
        
        // Проверяем горизонтальную линию
        if (HORIZONTAL_RULE_REGEX.test(textBeforeCursor)) {
          editor.update(() => {
            node.setTextContent(textContent.slice(textOffset));
            // Вставляем горизонтальную линию как ноду
            const hr = $createHorizontalRuleNode();
            $insertNodeToNearestRoot(hr);
          });
          return true;
        }
        
        return false;
      },
      COMMAND_PRIORITY_LOW,
    );

    return () => {
      removeSpaceListener();
    };
  }, [editor]);

  return null;
}

export default MarkdownShortcutsPlugin;
