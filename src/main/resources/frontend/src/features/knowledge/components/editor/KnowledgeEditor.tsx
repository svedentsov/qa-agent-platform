/**
 * Основной компонент WYSIWYG редактора для Базы знаний.
 * Использует Lexical 0.21.0 с классическим Plugin API.
 */
import React, { FC, useCallback, useEffect, useMemo, useState } from 'react';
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
  $createParagraphNode,
  $getRoot,
  COMMAND_PRIORITY_LOW,
  KEY_DOWN_COMMAND,
  type Klass,
  type LexicalNode,
} from 'lexical';
import {
  $convertFromMarkdownString,
  $convertToMarkdownString,
  CHECK_LIST,
  CODE,
  ELEMENT_TRANSFORMERS,
  MULTILINE_ELEMENT_TRANSFORMERS,
  TEXT_FORMAT_TRANSFORMERS,
  TEXT_MATCH_TRANSFORMERS,
  type MultilineElementTransformer,
  type Transformer,
} from '@lexical/markdown';
import { TableNode, TableCellNode, TableRowNode } from '@lexical/table';
import { CodeNode, CodeHighlightNode } from '@lexical/code';
import { ListNode, ListItemNode } from '@lexical/list';
import { $createQuoteNode, $isQuoteNode, HeadingNode, QuoteNode } from '@lexical/rich-text';
import { LinkNode, AutoLinkNode } from '@lexical/link';

import {
  $createMermaidNode,
  $isMermaidNode,
  HorizontalRuleNode,
  ImageNode,
  MermaidNode,
} from './nodes';
import theme from './theme';
import EditorToolbar from './EditorToolbar';
import { ScrollOverlay } from '../../../../components/scroll';
import { MARKDOWN_SURFACE_CLASS } from '../../../../components/shared/atoms';
import styles from './KnowledgeEditor.module.css';

import { CodeHighlightPlugin, normalizeLanguage } from './plugins/CodeHighlightPlugin';
import { MarkdownShortcutsPlugin } from './plugins/MarkdownShortcutsPlugin';
import { FloatingTextFormatToolbarPlugin } from './plugins/FloatingTextFormatToolbarPlugin';
import { ComponentPickerPlugin } from './plugins/ComponentPickerPlugin';
import TableCellResizerPlugin from './plugins/TableCellResizerPlugin';

import { TABLE } from './transformers/tableTransformer';
import { HR } from './transformers/hrTransformer';
import { IMAGE } from './transformers/imageTransformer';

interface KnowledgeEditorProps {
  initialContent?: string;
  onChange?: (markdown: string) => void;
  onSave?: (markdown: string) => void;
  editable?: boolean;
  className?: string;
}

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

const MERMAID: MultilineElementTransformer = {
  dependencies: [MermaidNode],
  export: (node) => {
    if (!$isMermaidNode(node)) {
      return null;
    }

    return `\`\`\`mermaid\n${node.getSource().trimEnd()}\n\`\`\``;
  },
  regExpStart: /^[ \t]*```mermaid\s*$/i,
  regExpEnd: /^[ \t]*```\s*$/,
  replace: (rootNode, _children, _startMatch, _endMatch, linesInBetween) => {
    if (!linesInBetween) {
      return false;
    }

    rootNode.append($createMermaidNode({
      source: linesInBetween.join('\n').trim(),
    }));
  },
  type: 'multiline-element',
};

const QUOTE_BLOCK: MultilineElementTransformer = {
  dependencies: [QuoteNode],
  export: (node, traverseChildren) => {
    if (!$isQuoteNode(node)) {
      return null;
    }

    const content = traverseChildren(node).trimEnd();
    return content
      .split('\n')
      .map((line) => (line ? `> ${line}` : '>'))
      .join('\n');
  },
  handleImportAfterStartMatch: ({ lines, rootNode, startLineIndex }) => {
    const quoteLines: string[] = [];
    let lineIndex = startLineIndex;

    for (; lineIndex < lines.length; lineIndex += 1) {
      const line = lines[lineIndex];

      if (!/^>\s?/.test(line)) {
        break;
      }

      quoteLines.push(line.replace(/^>\s?/, ''));
    }

    if (quoteLines.length === 0) {
      return null;
    }

    const quoteNode = $createQuoteNode();
    rootNode.append(quoteNode);
    $convertFromMarkdownString(quoteLines.join('\n'), MARKDOWN_TRANSFORMERS, quoteNode);

    return [true, lineIndex - 1];
  },
  regExpStart: /^>\s?/,
  replace: () => true,
  type: 'multiline-element',
};

export const MARKDOWN_TRANSFORMERS: Array<Transformer> = [
  TABLE,
  HR,
  IMAGE,
  QUOTE_BLOCK,
  MERMAID,
  CODE_WITH_LANGUAGE_NORMALIZATION,
  CHECK_LIST,
  ...ELEMENT_TRANSFORMERS,
  ...MULTILINE_ELEMENT_TRANSFORMERS,
  ...TEXT_FORMAT_TRANSFORMERS,
  ...TEXT_MATCH_TRANSFORMERS,
];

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

function importMarkdownIntoEditor(markdown: string): void {
  const root = $getRoot();
  root.clear();

  const normalizedMarkdown = normalizeImportedMarkdownContent(markdown);
  if (normalizedMarkdown.trim()) {
    $convertFromMarkdownString(normalizedMarkdown, MARKDOWN_TRANSFORMERS);
    return;
  }

  root.append($createParagraphNode());
}

const SyncPlugin: FC<{
  onChange?: (markdown: string) => void;
  onMarkdownChange?: (markdown: string) => void;
}> = ({ onChange, onMarkdownChange }) => {
  const [editor] = useLexicalComposerContext();
  const onChangeRef = React.useRef(onChange);
  const onMarkdownChangeRef = React.useRef(onMarkdownChange);
  const prevContentRef = React.useRef<string>('');
  const isFirstRenderRef = React.useRef(true);

  onChangeRef.current = onChange;
  onMarkdownChangeRef.current = onMarkdownChange;

  useEffect(() => {
    const removeUpdateListener = editor.registerUpdateListener(({ editorState }) => {
      editorState.read(() => {
        const markdown = $convertToMarkdownString(MARKDOWN_TRANSFORMERS);

        if (isFirstRenderRef.current) {
          isFirstRenderRef.current = false;
          prevContentRef.current = markdown;
          return;
        }

        if (markdown !== prevContentRef.current) {
          prevContentRef.current = markdown;
          onMarkdownChangeRef.current?.(markdown);
          onChangeRef.current?.(markdown);
        }
      });
    });

    return () => {
      removeUpdateListener();
    };
  }, [editor]);

  return null;
};

const SavePlugin: FC<{
  onSave?: (markdown: string) => void;
}> = ({ onSave }) => {
  const [editor] = useLexicalComposerContext();

  useEffect(() => {
    return editor.registerCommand(
      KEY_DOWN_COMMAND,
      (event: KeyboardEvent) => {
        if ((event.ctrlKey || event.metaKey) && event.key === 's') {
          event.preventDefault();
          editor.getEditorState().read(() => {
            onSave?.($convertToMarkdownString(MARKDOWN_TRANSFORMERS));
          });
          return true;
        }
        return false;
      },
      COMMAND_PRIORITY_LOW,
    );
  }, [editor, onSave]);

  return null;
};

const EditablePlugin: FC<{ editable: boolean }> = ({ editable }) => {
  const [editor] = useLexicalComposerContext();

  useEffect(() => {
    editor.setEditable(editable);
  }, [editor, editable]);

  return null;
};

const RawMarkdownPanel: FC<{
  markdown: string;
  onMarkdownChange: (markdown: string) => void;
  onChange?: (markdown: string) => void;
  onSave?: (markdown: string) => void;
  editable: boolean;
}> = ({ markdown, onMarkdownChange, onChange, onSave, editable }) => {
  const [editor] = useLexicalComposerContext();

  const commitRawMarkdown = useCallback(() => {
    editor.update(() => {
      importMarkdownIntoEditor(markdown);
    });
  }, [editor, markdown]);

  const handleChange = useCallback((event: React.ChangeEvent<HTMLTextAreaElement>) => {
    const nextMarkdown = event.target.value;
    onMarkdownChange(nextMarkdown);
    onChange?.(nextMarkdown);
  }, [onChange, onMarkdownChange]);

  const handleKeyDown = useCallback((event: React.KeyboardEvent<HTMLTextAreaElement>) => {
    if ((event.ctrlKey || event.metaKey) && event.key === 's') {
      event.preventDefault();
      commitRawMarkdown();
      onSave?.(markdown);
    }
  }, [commitRawMarkdown, markdown, onSave]);

  return (
    <section className={styles.rawMarkdownPanel} aria-label="Raw Markdown">
      <div className={styles.rawMarkdownHeader}>Raw Markdown</div>
      <textarea
        className={styles.rawMarkdownTextarea}
        value={markdown}
        onChange={handleChange}
        onBlur={commitRawMarkdown}
        onKeyDown={handleKeyDown}
        readOnly={!editable}
        spellCheck={false}
      />
    </section>
  );
};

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
    HorizontalRuleNode,
    ImageNode,
    MermaidNode,
  ] as Array<Klass<LexicalNode>>,
};

const KnowledgeEditor: FC<KnowledgeEditorProps> = ({
  initialContent = '',
  onChange,
  onSave,
  editable = true,
  className,
}) => {
  const [showRaw, setShowRaw] = useState(false);
  const [rawMarkdown, setRawMarkdown] = useState(() => normalizeImportedMarkdownContent(initialContent));
  const initialContentRef = React.useRef(normalizeImportedMarkdownContent(initialContent));

  useEffect(() => {
    setRawMarkdown(normalizeImportedMarkdownContent(initialContent));
  }, [initialContent]);

  const config = useMemo(() => ({
    ...editorConfig,
    editorState: initialContentRef.current
      ? () => {
          importMarkdownIntoEditor(initialContentRef.current);
        }
      : undefined,
  }), []);

  return (
    <LexicalComposer initialConfig={config}>
      <div className={`${styles.editorWrapper} ${className || ''}`}>
        <EditorToolbar
          showRaw={showRaw}
          onToggleRaw={() => setShowRaw((current) => !current)}
        />
        {showRaw && (
          <RawMarkdownPanel
            markdown={rawMarkdown}
            onMarkdownChange={setRawMarkdown}
            onChange={onChange}
            onSave={onSave}
            editable={editable}
          />
        )}
        <div className={styles.editorContainer}>
          <ScrollOverlay className={styles.editorInner}>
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
            <EditablePlugin editable={editable} />
            <SyncPlugin
              onChange={onChange}
              onMarkdownChange={setRawMarkdown}
            />
            {onSave && <SavePlugin onSave={onSave} />}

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
