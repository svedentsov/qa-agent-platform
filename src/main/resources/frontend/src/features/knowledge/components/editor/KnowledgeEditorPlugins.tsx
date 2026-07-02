import React, { FC, useCallback, useEffect } from 'react';
import { AutoLinkPlugin } from '@lexical/react/LexicalAutoLinkPlugin';
import { useLexicalComposerContext } from '@lexical/react/LexicalComposerContext';
import {
  COMMAND_PRIORITY_LOW,
  KEY_DOWN_COMMAND,
} from 'lexical';
import { $convertToMarkdownString } from '@lexical/markdown';
import { AutoLinkNode } from '@lexical/link';

import styles from './KnowledgeEditor.module.css';
import {
  MARKDOWN_TRANSFORMERS,
  importMarkdownIntoEditor,
} from './knowledgeEditorMarkdown';

export const SyncPlugin: FC<{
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

export const SavePlugin: FC<{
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
