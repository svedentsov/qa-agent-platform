import React, { FC, useCallback, useEffect } from 'react';
import { AutoLinkPlugin } from '@lexical/react/LexicalAutoLinkPlugin';
import { useLexicalComposerContext } from '@lexical/react/LexicalComposerContext';
import {
  $createParagraphNode,
  $getRoot,
  $isParagraphNode,
  $isRootNode,
  COMMAND_PRIORITY_LOW,
  KEY_DOWN_COMMAND,
} from 'lexical';
import {
  $convertToMarkdownString,
  type Transformer,
} from '@lexical/markdown';
import { AutoLinkNode } from '@lexical/link';
import { $isTableNode, TableNode } from '@lexical/table';

import styles from './KnowledgeEditor.module.css';
import {
  MARKDOWN_TRANSFORMERS,
  importMarkdownIntoEditor,
} from './knowledgeEditorMarkdown';

export const TERMINAL_TABLE_BOOTSTRAP_TAG =
  'knowledge-editor-terminal-table-bootstrap';

const isTerminalTableAffordanceOnlyChange = (
  previousMarkdown: string,
  nextMarkdown: string,
): boolean => {
  if (
    nextMarkdown !== `${previousMarkdown}\n`
    && previousMarkdown !== `${nextMarkdown}\n`
  ) return false;

  const terminalParagraph = $getRoot().getLastChild();
  return $isParagraphNode(terminalParagraph)
    && terminalParagraph.getTextContentSize() === 0
    && $isTableNode(terminalParagraph.getPreviousSibling());
};

export const SyncPlugin: FC<{
  onChange?: (markdown: string) => void;
  onMarkdownChange?: (markdown: string) => void;
  restoreMarkdownFromVisual?: (markdown: string) => string;
  markdownTransformers?: Array<Transformer>;
}> = ({
  onChange,
  onMarkdownChange,
  restoreMarkdownFromVisual = (markdown) => markdown,
  markdownTransformers = MARKDOWN_TRANSFORMERS,
}) => {
  const [editor] = useLexicalComposerContext();
  const onChangeRef = React.useRef(onChange);
  const onMarkdownChangeRef = React.useRef(onMarkdownChange);
  const prevContentRef = React.useRef<string>('');

  onChangeRef.current = onChange;
  onMarkdownChangeRef.current = onMarkdownChange;

  useEffect(() => {
    editor.getEditorState().read(() => {
      prevContentRef.current = restoreMarkdownFromVisual(
        $convertToMarkdownString(markdownTransformers),
      );
    });

    const removeUpdateListener = editor.registerUpdateListener(({
      editorState,
      tags,
    }) => {
      editorState.read(() => {
        const markdown = restoreMarkdownFromVisual(
          $convertToMarkdownString(markdownTransformers),
        );

        if (
          tags.has(TERMINAL_TABLE_BOOTSTRAP_TAG)
          || isTerminalTableAffordanceOnlyChange(
            prevContentRef.current,
            markdown,
          )
        ) {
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
  }, [editor, markdownTransformers, restoreMarkdownFromVisual]);

  return null;
};

export const ensureEditableParagraphAfterTerminalTable = (
  tableNode: TableNode,
): void => {
  const parent = tableNode.getParent();
  if (!$isRootNode(parent) || tableNode.getNextSibling() !== null) return;

  tableNode.insertAfter($createParagraphNode());
};

export const TerminalTableParagraphPlugin: FC = () => {
  const [editor] = useLexicalComposerContext();

  useEffect(() => {
    // A trailing paragraph is an editor affordance, not a user-authored change.
    // Seed it before subscribing the transform so opening a terminal table does
    // not immediately mark an otherwise pristine document as dirty.
    editor.update(() => {
      const terminalNode = $getRoot().getLastChild();
      if ($isTableNode(terminalNode)) {
        ensureEditableParagraphAfterTerminalTable(terminalNode);
      }
    }, { tag: TERMINAL_TABLE_BOOTSTRAP_TAG });

    return editor.registerNodeTransform(
      TableNode,
      ensureEditableParagraphAfterTerminalTable,
    );
  }, [editor]);

  return null;
};

export const SavePlugin: FC<{
  onSave?: (markdown: string) => void;
  restoreMarkdownFromVisual?: (markdown: string) => string;
  markdownTransformers?: Array<Transformer>;
}> = ({
  onSave,
  restoreMarkdownFromVisual = (markdown) => markdown,
  markdownTransformers = MARKDOWN_TRANSFORMERS,
}) => {
  const [editor] = useLexicalComposerContext();

  useEffect(() => {
    return editor.registerCommand(
      KEY_DOWN_COMMAND,
      (event: KeyboardEvent) => {
        if ((event.ctrlKey || event.metaKey) && event.key === 's') {
          event.preventDefault();
          editor.getEditorState().read(() => {
            onSave?.(restoreMarkdownFromVisual(
              $convertToMarkdownString(markdownTransformers),
            ));
          });
          return true;
        }
        return false;
      },
      COMMAND_PRIORITY_LOW,
    );
  }, [editor, markdownTransformers, onSave, restoreMarkdownFromVisual]);

  return null;
};

export const EditablePlugin: FC<{ editable: boolean }> = ({ editable }) => {
  const [editor] = useLexicalComposerContext();

  useEffect(() => {
    editor.setEditable(editable);
  }, [editor, editable]);

  return null;
};

export const RawMarkdownPanel: FC<{
  markdown: string;
  onMarkdownChange: (markdown: string) => void;
  onChange?: (markdown: string) => void;
  onSave?: (markdown: string) => void;
  editable: boolean;
  transformMarkdownForVisual?: (markdown: string) => string;
  markdownTransformers?: Array<Transformer>;
}> = ({
  markdown,
  onMarkdownChange,
  onChange,
  onSave,
  editable,
  transformMarkdownForVisual = (value) => value,
  markdownTransformers = MARKDOWN_TRANSFORMERS,
}) => {
  const [editor] = useLexicalComposerContext();

  const commitRawMarkdown = useCallback(() => {
    editor.update(() => {
      importMarkdownIntoEditor(
        transformMarkdownForVisual(markdown),
        markdownTransformers,
      );
    });
  }, [editor, markdown, markdownTransformers, transformMarkdownForVisual]);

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
    <section className={styles.rawMarkdownPanel} aria-label="Исходный Markdown">
      <div className={styles.rawMarkdownHeader}>Исходный Markdown</div>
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

export const UrlMatcherPlugin: FC = () => {
  const [editor] = useLexicalComposerContext();

  useEffect(() => {
    if (!editor.hasNodes([AutoLinkNode])) {
      console.warn('UrlMatcherPlugin: AutoLinkNode не зарегистрирован в редакторе');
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
