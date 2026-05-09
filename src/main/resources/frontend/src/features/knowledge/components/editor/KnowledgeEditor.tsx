/**
 * Основной компонент WYSIWYG редактора для Базы знаний
 * Использует Lexical 0.21.0 с классическим Plugin API
 */
import React, { FC, useCallback, useEffect, useState, useMemo } from 'react';
import { LexicalComposer } from '@lexical/react/LexicalComposer';
import { useLexicalComposerContext } from '@lexical/react/LexicalComposerContext';
import { ContentEditable } from '@lexical/react/LexicalContentEditable';
import { LexicalErrorBoundary } from '@lexical/react/LexicalErrorBoundary';
import { RichTextPlugin } from '@lexical/react/LexicalRichTextPlugin';
import { HistoryPlugin } from '@lexical/react/LexicalHistoryPlugin';
import { TabIndentationPlugin } from '@lexical/react/LexicalTabIndentationPlugin';
import { TablePlugin } from '@lexical/react/LexicalTablePlugin';
import { ListPlugin } from '@lexical/react/LexicalListPlugin';
import { CheckListPlugin } from '@lexical/react/LexicalCheckListPlugin';
import { LinkPlugin } from '@lexical/react/LexicalLinkPlugin';
import { AutoLinkPlugin } from '@lexical/react/LexicalAutoLinkPlugin';
import {
  $getRoot,
  $getSelection,
  $createRangeSelection,
  EditorState,
  $createParagraphNode,
  $createTextNode,
  Klass,
  LexicalNode,
  Spread,
} from 'lexical';
import { 
  $convertFromMarkdownString, 
  $convertToMarkdownString, 
  TRANSFORMERS,
  CODE,
  CHECK_LIST,
  ELEMENT_TRANSFORMERS,
  MULTILINE_ELEMENT_TRANSFORMERS,
  TEXT_FORMAT_TRANSFORMERS,
  TEXT_MATCH_TRANSFORMERS,
  Transformer,
  MultilineElementTransformer,
} from '@lexical/markdown';
import { TableNode, TableCellNode, TableRowNode } from '@lexical/table';
import { CodeNode, CodeHighlightNode } from '@lexical/code';
import { ListNode, ListItemNode } from '@lexical/list';
import { HeadingNode, QuoteNode } from '@lexical/rich-text';
import { LinkNode, AutoLinkNode } from '@lexical/link';

// Кастомные ноды
import { HorizontalRuleNode, ImageNode } from './nodes';

import theme from './theme';
import EditorToolbar from './EditorToolbar';
import { ScrollOverlay } from '../../../../components/scroll';
import { MARKDOWN_SURFACE_CLASS } from '../../../../components/shared/atoms';
import styles from './KnowledgeEditor.module.css';

// Новые плагины
import { CodeHighlightPlugin, normalizeLanguage } from './plugins/CodeHighlightPlugin';
import { MarkdownShortcutsPlugin } from './plugins/MarkdownShortcutsPlugin';
import { FloatingTextFormatToolbarPlugin } from './plugins/FloatingTextFormatToolbarPlugin';
import { ComponentPickerPlugin } from './plugins/ComponentPickerPlugin';
import TableCellResizerPlugin from './plugins/TableCellResizerPlugin';
import { useLayoutEffect } from 'react';

// Markdown трансформеры
import { TABLE } from './transformers/tableTransformer';
import { HR } from './transformers/hrTransformer';
import { IMAGE } from './transformers/imageTransformer';

function normalizeCodeFenceStartMatch(startMatch: Array<string>): Array<string> {
  const normalizedStartMatch = [...startMatch];
  normalizedStartMatch[1] = normalizeLanguage(startMatch[1] || 'plaintext');
  return normalizedStartMatch;
}

const CODE_WITH_LANGUAGE_NORMALIZATION: MultilineElementTransformer = {
  ...CODE,
  regExpStart: /^[ \t]*```([^\s`]*)?/,
  replace: (rootNode, children, startMatch, endMatch, linesInBetween, isImport) =>
    CODE.replace(
      rootNode,
      children,
      normalizeCodeFenceStartMatch(startMatch),
      endMatch,
      linesInBetween,
      isImport,
    ),
};

// Расширенные трансформеры для Markdown (включая таблицы, HR, изображения)
const MARKDOWN_TRANSFORMERS: Array<Transformer> = [
  TABLE,
  HR,
  IMAGE,
  CODE_WITH_LANGUAGE_NORMALIZATION,
  CHECK_LIST,
  ...ELEMENT_TRANSFORMERS,
  ...MULTILINE_ELEMENT_TRANSFORMERS,
  ...TEXT_FORMAT_TRANSFORMERS,
  ...TEXT_MATCH_TRANSFORMERS,
];

interface KnowledgeEditorProps {
  initialContent?: string;
  onChange?: (markdown: string) => void;
  onSave?: (markdown: string) => void;
  editable?: boolean;
  className?: string;
}

const HTML_BREAK_PATTERN = /(&lt;\s*br\s*\/?\s*&gt;|<\s*br\s*\/?\s*>)/gi;

function normalizeImportedMarkdownContent(content: string): string {
  if (!content || !HTML_BREAK_PATTERN.test(content)) {
    HTML_BREAK_PATTERN.lastIndex = 0;
    return content;
  }
  HTML_BREAK_PATTERN.lastIndex = 0;

  return content
    .split(/((?:\r?\n){2,})/)
    .map((block) => {
      if (!HTML_BREAK_PATTERN.test(block)) {
        HTML_BREAK_PATTERN.lastIndex = 0;
        return block;
      }
      HTML_BREAK_PATTERN.lastIndex = 0;

      const decoded = block.replace(HTML_BREAK_PATTERN, '\n').trim();
      const isJsonObject = decoded.startsWith('{') && decoded.endsWith('}');
      const isJsonArray = decoded.startsWith('[') && decoded.endsWith(']');
      const looksLikeJson = (isJsonObject || isJsonArray) && decoded.includes('"') && decoded.includes('\n');

      return looksLikeJson ? `\`\`\`json\n${decoded}\n\`\`\`` : block;
    })
    .join('');
}

/**
 * Плагин для синхронизации контента с родительским компонентом
 */
const SyncPlugin: FC<{
  onChange?: (markdown: string) => void;
}> = ({ onChange }) => {
  const [editor] = useLexicalComposerContext();
  // Сохраняем onChange в ref, чтобы не пересоздавать listener
  const onChangeRef = React.useRef(onChange);
  onChangeRef.current = onChange;
  // Храним предыдущий контент для сравнения
  const prevContentRef = React.useRef<string>('');
  // Флаг первого рендера
  const isFirstRenderRef = React.useRef(true);
  
  // Отслеживание изменений - регистрируем только один раз
  useEffect(() => {
    const removeUpdateListener = editor.registerUpdateListener(
      ({ editorState }) => {
        editorState.read(() => {
          const markdown = $convertToMarkdownString(MARKDOWN_TRANSFORMERS);
          
          // Игнорируем первый вызов (инициализация редактора)
          if (isFirstRenderRef.current) {
            isFirstRenderRef.current = false;
            prevContentRef.current = markdown;
            return;
          }
          
          // Вызываем onChange только если контент изменился
          if (markdown !== prevContentRef.current) {
            prevContentRef.current = markdown;
            onChangeRef.current?.(markdown);
          }
        });
      }
    );
    
    return () => {
      removeUpdateListener();
    };
  }, [editor]);
  
  return null;
};

/**
 * Плагин для обработки горячих клавиш
 */
const SavePlugin: FC<{
  onSave?: (markdown: string) => void;
}> = ({ onSave }) => {
  const [editor] = useLexicalComposerContext();
  
  useEffect(() => {
    const removeListener = editor.registerCommand(
      'keydown' as any,
      (event: KeyboardEvent) => {
        if ((event.ctrlKey || event.metaKey) && event.key === 's') {
          event.preventDefault();
          if (onSave) {
            editor.getEditorState().read(() => {
              const markdown = $convertToMarkdownString(MARKDOWN_TRANSFORMERS);
              onSave(markdown);
            });
          }
          return true;
        }
        return false;
      },
      0
    );
    
    return () => {
      removeListener();
    };
  }, [editor, onSave]);
  
  return null;
};

/**
 * Плагин для авто-ссылок
 */
const UrlMatcherPlugin: FC = () => {
  const [editor] = useLexicalComposerContext();
  
  useEffect(() => {
    if (!editor.hasNodes([AutoLinkNode])) {
      console.warn('UrlMatcherPlugin: AutoLinkNode not registered on editor');
      return;
    }
  }, [editor]);
  
  return (
    <AutoLinkPlugin
      matchers={[
        (text: string) => {
          const match = /((https?:\/\/|www\.)[^\s<]+[^\s<.,:;!?])/g.exec(text);
          if (match === null) return null;
          const start = match.index;
          const end = start + match[0].length;
          return {
            index: start,
            length: end - start,
            text: match[0],
            url: match[0].startsWith('http') ? match[0] : `https://${match[0]}`,
          };
        },
      ]}
    />
  );
};

/**
 * Конфигурация редактора
 */
const editorConfig = {
  namespace: 'KnowledgeEditor',
  theme,
  onError: (error: Error) => {
    console.error('Lexical error:', error);
  },
  nodes: [
    HeadingNode,
    QuoteNode,
    ListNode,
    ListItemNode,
    LinkNode,
    AutoLinkNode,
    TableNode,
    TableCellNode,
    TableRowNode,
    CodeNode,
    CodeHighlightNode,
    // Кастомные ноды
    HorizontalRuleNode,
    ImageNode,
  ] as Array<Klass<LexicalNode>>,
};

/**
 * Основной компонент редактора
 */
const KnowledgeEditor: FC<KnowledgeEditorProps> = ({
  initialContent = '',
  onChange,
  onSave,
  editable = true,
  className,
}) => {
  const [isReady, setIsReady] = useState(false);
  
  // Сохраняем начальный контент только при первом рендере
  const initialContentRef = React.useRef(normalizeImportedMarkdownContent(initialContent));
  
  // Ref для anchor элемента
  const editorRef = React.useRef<HTMLDivElement | null>(null);

  // Конфигурация редактора - создаётся только один раз
  const config = useMemo(() => ({
    ...editorConfig,
    editorState: initialContentRef.current 
      ? () => {
          $convertFromMarkdownString(initialContentRef.current, MARKDOWN_TRANSFORMERS);
        }
      : undefined,
  }), []);
  
  // Установка anchor элемента после монтирования
  const onRef = (el: HTMLDivElement | null) => {
    if (el !== null) {
      editorRef.current = el;
    }
  };

  return (
    <LexicalComposer initialConfig={config}>
      <div className={`${styles.editorWrapper} ${className || ''}`}>
        <EditorToolbar />
        <div className={styles.editorContainer}>
          <ScrollOverlay className={styles.editorInner} ref={onRef}>
            <RichTextPlugin
              contentEditable={
                <ContentEditable
                  className={`${styles.contentEditable} ${MARKDOWN_SURFACE_CLASS}`}
                />
              }
              ErrorBoundary={LexicalErrorBoundary}
            />
            <HistoryPlugin />
            <ListPlugin />
            <CheckListPlugin />
            <LinkPlugin />
            <UrlMatcherPlugin />
            <TabIndentationPlugin maxIndent={7} />
            <TablePlugin hasCellMerge={true} hasCellBackgroundColor={true} />
            <TableCellResizerPlugin />
            <SyncPlugin 
              onChange={onChange}
            />
            {onSave && <SavePlugin onSave={onSave} />}
            
            {/* Новые плагины */}
            <CodeHighlightPlugin />
            <MarkdownShortcutsPlugin />
            <FloatingTextFormatToolbarPlugin />
            <ComponentPickerPlugin />
          </ScrollOverlay>
        </div>
      </div>
    </LexicalComposer>
  );
};

export default React.memo(KnowledgeEditor);
export { MARKDOWN_TRANSFORMERS };
