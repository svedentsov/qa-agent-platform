/**
 * Основной компонент WYSIWYG редактора для Базы знаний.
 * Использует Lexical 0.21.0 с классическим Plugin API.
 */
import React, { FC, useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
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
import { MarkdownRenderer } from '../../../chat/components/MarkdownRenderer';
import chatViewStyles from '../../../../components/markdown/ChatMarkdownView.module.css';
import {
  TableOfContents,
  type TableOfContentsItem,
  type TableOfContentsItemSelectHandler,
} from '../../../../components/table-of-contents';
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
  showTableOfContents?: boolean;
  showPageTitle?: boolean;
  pageTitle?: string;
  pageTitlePlaceholder?: string;
  canEditTitle?: boolean;
  onTitleChange?: (title: string) => void;
  toolbarPortalTarget?: HTMLElement | null;
}

const TOC_HEADING_ID_PREFIX = 'knowledge-heading';
const TOC_PRIMARY_HEADING_SELECTOR = 'h1, h2';
const TOC_FALLBACK_HEADING_SELECTOR = 'h1, h2, h3';
const TOC_SCROLL_OFFSET = 24;
const TOC_ACTIVE_OFFSET = 32;
const TOC_BOTTOM_EDGE_THRESHOLD = 2;
const EDITOR_SCROLL_CONTAINER_SELECTOR = '[data-knowledge-editor-scroll="true"]';
const INITIAL_VIEWPORT_RESET_DELAYS_MS = [0, 80, 240, 500, 1_000, 1_800];
type TocHeadingItem = Omit<TableOfContentsItem, 'level'> & { level: number };

function normalizeCodeFenceStartMatch(startMatch: Array<string>): Array<string> {
  const normalizedStartMatch = [...startMatch];
  normalizedStartMatch[1] = normalizeLanguage(startMatch[1] || 'plaintext');
  return normalizedStartMatch;
}

function getContentSurface(scrollContainer: HTMLElement): HTMLElement {
  return scrollContainer.querySelector<HTMLElement>('[contenteditable]') ?? scrollContainer;
}

function resetScrollContainerToStart(scrollContainer: HTMLElement | null): void {
  if (!scrollContainer) {
    return;
  }

  scrollContainer.scrollTo({ left: 0, top: 0 });
  scrollContainer.scrollLeft = 0;
  scrollContainer.scrollTop = 0;
}

function getTocHeadingElements(scrollContainer: HTMLElement): HTMLHeadingElement[] {
  const contentSurface = getContentSurface(scrollContainer);
  const primaryHeadings = Array.from(
    contentSurface.querySelectorAll<HTMLHeadingElement>(TOC_PRIMARY_HEADING_SELECTOR),
  );

  if (primaryHeadings.length >= 2) {
    return primaryHeadings;
  }

  return Array.from(
    contentSurface.querySelectorAll<HTMLHeadingElement>(TOC_FALLBACK_HEADING_SELECTOR),
  );
}

function slugifyHeadingTitle(title: string): string {
  return title
    .trim()
    .toLowerCase()
    .normalize('NFC')
    .replace(/[^\p{L}\p{N}]+/gu, '-')
    .replace(/^-+|-+$/g, '') || 'section';
}

function getHeadingLevel(heading: HTMLHeadingElement): number {
  const level = Number.parseInt(heading.tagName.slice(1), 10);
  return Number.isNaN(level) ? 2 : level;
}

function assignHeadingIds(headings: HTMLHeadingElement[]): TocHeadingItem[] {
  const slugCounts = new Map<string, number>();

  return headings
    .map((heading) => {
      const title = heading.textContent?.trim().replace(/\s+/g, ' ') ?? '';
      if (!title) {
        return null;
      }

      const slug = slugifyHeadingTitle(title);
      const nextCount = (slugCounts.get(slug) ?? 0) + 1;
      slugCounts.set(slug, nextCount);

      const id = `${TOC_HEADING_ID_PREFIX}-${slug}${nextCount > 1 ? `-${nextCount}` : ''}`;
      heading.id = id;

      return {
        id,
        level: getHeadingLevel(heading),
        title,
      };
    })
    .filter((heading): heading is TocHeadingItem => heading !== null);
}

function areTocHeadingsEqual(left: TocHeadingItem[], right: TocHeadingItem[]): boolean {
  if (left.length !== right.length) {
    return false;
  }

  return left.every((heading, index) => {
    const nextHeading = right[index];
    return heading.id === nextHeading.id
      && heading.level === nextHeading.level
      && heading.title === nextHeading.title;
  });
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
    root.selectStart();
    return;
  }

  root.append($createParagraphNode());
  root.selectStart();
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
  showTableOfContents = false,
  showPageTitle = true,
  pageTitle = '',
  pageTitlePlaceholder = 'Название страницы',
  canEditTitle = false,
  onTitleChange,
  toolbarPortalTarget,
}) => {
  const [showRaw, setShowRaw] = useState(false);
  const [rawMarkdown, setRawMarkdown] = useState(() => normalizeImportedMarkdownContent(initialContent));
  const [tocHeadings, setTocHeadings] = useState<TocHeadingItem[]>([]);
  const [activeHeadingId, setActiveHeadingId] = useState<string | null>(null);
  const initialContentRef = useRef(normalizeImportedMarkdownContent(initialContent));
  const editorContainerRef = useRef<HTMLDivElement | null>(null);
  const hasRestoredHashRef = useRef(false);

  useEffect(() => {
    setRawMarkdown(normalizeImportedMarkdownContent(initialContent));
  }, [initialContent]);

  const config = useMemo(() => ({
    ...editorConfig,
    editable,
    editorState: initialContentRef.current
      ? () => {
          importMarkdownIntoEditor(initialContentRef.current);
        }
      : undefined,
  }), [editable]);

  const tableOfContentsEnabled = showTableOfContents || !editable;
  const shouldShowTableOfContents = tableOfContentsEnabled && !showRaw && tocHeadings.length > 1;
  const shouldUseToolbarPortal = toolbarPortalTarget !== undefined;
  const editorToolbar = editable ? (
    <EditorToolbar
      showRaw={showRaw}
      onToggleRaw={() => setShowRaw((current) => !current)}
    />
  ) : null;
  const pageTitleFallback = pageTitle || pageTitlePlaceholder;

  const getScrollContainer = useCallback(() => {
    const editorElement = editorContainerRef.current;

    if (editorElement) {
      return editorElement.matches(EDITOR_SCROLL_CONTAINER_SELECTOR)
        ? editorElement
        : editorElement.querySelector<HTMLElement>(EDITOR_SCROLL_CONTAINER_SELECTOR);
    }

    return document.querySelector<HTMLElement>(EDITOR_SCROLL_CONTAINER_SELECTOR);
  }, []);

  useLayoutEffect(() => {
    if (!editable) {
      return undefined;
    }

    let disposed = false;
    const frameIds: number[] = [];
    const timeoutIds: number[] = [];

    const resetViewport = () => {
      if (!disposed) {
        resetScrollContainerToStart(getScrollContainer());
      }
    };

    resetViewport();
    frameIds.push(window.requestAnimationFrame(() => {
      resetViewport();
      frameIds.push(window.requestAnimationFrame(resetViewport));
    }));
    INITIAL_VIEWPORT_RESET_DELAYS_MS.forEach((delay) => {
      timeoutIds.push(window.setTimeout(resetViewport, delay));
    });

    return () => {
      disposed = true;
      frameIds.forEach((frameId) => window.cancelAnimationFrame(frameId));
      timeoutIds.forEach((timeoutId) => window.clearTimeout(timeoutId));
    };
  }, [editable, getScrollContainer]);

  const refreshTableOfContents = useCallback(() => {
    const scrollContainer = getScrollContainer();
    if (!tableOfContentsEnabled || !scrollContainer) {
      setTocHeadings([]);
      setActiveHeadingId(null);
      return;
    }

    const nextHeadings = assignHeadingIds(getTocHeadingElements(scrollContainer));
    setTocHeadings((currentHeadings) => (
      areTocHeadingsEqual(currentHeadings, nextHeadings) ? currentHeadings : nextHeadings
    ));
    setActiveHeadingId((currentActiveId) => {
      if (currentActiveId && nextHeadings.some((heading) => heading.id === currentActiveId)) {
        return currentActiveId;
      }

      return nextHeadings[0]?.id ?? null;
    });
  }, [getScrollContainer, tableOfContentsEnabled]);

  const updateActiveHeading = useCallback(() => {
    const scrollContainer = getScrollContainer();
    if (!tableOfContentsEnabled || !scrollContainer) {
      return;
    }

    const headings = getTocHeadingElements(scrollContainer).filter((heading) => heading.id);
    if (headings.length === 0) {
      setActiveHeadingId(null);
      return;
    }

    const maxScrollTop = Math.max(scrollContainer.scrollHeight - scrollContainer.clientHeight, 0);
    if (scrollContainer.scrollTop >= maxScrollTop - TOC_BOTTOM_EDGE_THRESHOLD) {
      setActiveHeadingId(headings[headings.length - 1].id);
      return;
    }

    const activationLine = scrollContainer.scrollTop + TOC_ACTIVE_OFFSET;
    const activeHeading = headings.reduce<HTMLHeadingElement>((current, heading) => {
      return heading.offsetTop <= activationLine ? heading : current;
    }, headings[0]);

    setActiveHeadingId(activeHeading.id);
  }, [getScrollContainer, tableOfContentsEnabled]);

  const scrollToHeading = useCallback((headingId: string, behavior: ScrollBehavior = 'auto') => {
    const scrollContainer = getScrollContainer();
    if (!scrollContainer) {
      return;
    }

    const targetHeading = getTocHeadingElements(scrollContainer).find((heading) => heading.id === headingId);
    if (!targetHeading) {
      return;
    }

    scrollContainer.scrollTo({
      behavior,
      top: Math.max(targetHeading.offsetTop - TOC_SCROLL_OFFSET, 0),
    });
    setActiveHeadingId(headingId);
  }, [getScrollContainer]);

  const handleTocItemSelect = useCallback<TableOfContentsItemSelectHandler>((event, heading) => {
    event.preventDefault();
    scrollToHeading(heading.id);

    const nextUrl = `${window.location.pathname}${window.location.search}#${heading.id}`;
    window.history.replaceState(null, '', nextUrl);
  }, [scrollToHeading]);

  useEffect(() => {
    if (!tableOfContentsEnabled) {
      setTocHeadings([]);
      setActiveHeadingId(null);
      return undefined;
    }

    let disposed = false;
    let setupFrameId: number | null = null;
    let refreshFrameId: number | null = null;
    let activeFrameId: number | null = null;
    let cleanupListeners: (() => void) | null = null;

    const scheduleRefresh = () => {
      if (refreshFrameId !== null) {
        return;
      }

      refreshFrameId = window.requestAnimationFrame(() => {
        refreshFrameId = null;
        refreshTableOfContents();
        updateActiveHeading();
      });
    };

    const scheduleActiveUpdate = () => {
      if (activeFrameId !== null) {
        return;
      }

      activeFrameId = window.requestAnimationFrame(() => {
        activeFrameId = null;
        updateActiveHeading();
      });
    };

    const setupObservers = () => {
      if (disposed) {
        return;
      }

      const scrollContainer = getScrollContainer();
      if (!scrollContainer) {
        setupFrameId = window.requestAnimationFrame(setupObservers);
        return;
      }

      const mutationObserver = new MutationObserver(scheduleRefresh);
      const resizeObserver = new ResizeObserver(scheduleRefresh);

      mutationObserver.observe(scrollContainer, {
        childList: true,
        characterData: true,
        subtree: true,
      });
      resizeObserver.observe(scrollContainer);
      Array.from(scrollContainer.children).forEach((child) => {
        if (child instanceof Element) {
          resizeObserver.observe(child);
        }
      });
      scrollContainer.addEventListener('scroll', scheduleActiveUpdate, { passive: true });
      window.addEventListener('resize', scheduleRefresh);

      cleanupListeners = () => {
        mutationObserver.disconnect();
        resizeObserver.disconnect();
        scrollContainer.removeEventListener('scroll', scheduleActiveUpdate);
        window.removeEventListener('resize', scheduleRefresh);
      };

      scheduleRefresh();
    };

    setupObservers();

    return () => {
      disposed = true;
      if (setupFrameId !== null) {
        window.cancelAnimationFrame(setupFrameId);
      }
      if (refreshFrameId !== null) {
        window.cancelAnimationFrame(refreshFrameId);
      }
      if (activeFrameId !== null) {
        window.cancelAnimationFrame(activeFrameId);
      }
      cleanupListeners?.();
    };
  }, [getScrollContainer, refreshTableOfContents, tableOfContentsEnabled, updateActiveHeading]);

  useEffect(() => {
    if (!tableOfContentsEnabled || hasRestoredHashRef.current || tocHeadings.length === 0) {
      return;
    }

    const headingIdFromHash = decodeURIComponent(window.location.hash.replace(/^#/, ''));
    if (!headingIdFromHash || !tocHeadings.some((heading) => heading.id === headingIdFromHash)) {
      hasRestoredHashRef.current = true;
      return;
    }

    hasRestoredHashRef.current = true;
    window.requestAnimationFrame(() => scrollToHeading(headingIdFromHash, 'auto'));
  }, [scrollToHeading, tableOfContentsEnabled, tocHeadings]);

  if (!editable) {
    return (
      <div className={`${styles.editorWrapper} ${styles.viewerWrapper} ${className || ''}`}>
        <div className={`${styles.editorBody} ${shouldShowTableOfContents ? styles.editorBodyWithToc : ''}`}>
          <ScrollOverlay
            ref={editorContainerRef}
            className={`${chatViewStyles.chatMessageContainer} ${styles.viewerScroll}`}
            data-knowledge-editor-scroll="true"
            hideHorizontalScrollbar
            scrollRight={false}
            verticalOverlayScope="parent"
          >
            <div className={chatViewStyles.messagesWrapper}>
              <div className={chatViewStyles.messageAnchor}>
                <div className={`${chatViewStyles.messageWrapper} ${chatViewStyles.assistant}`} tabIndex={-1}>
                  <div className={chatViewStyles.contentWrapper}>
                    <MarkdownRenderer
                      className={`${chatViewStyles.bubble} ${chatViewStyles.assistantBubble}`}
                      content={rawMarkdown}
                    />
                  </div>
                </div>
              </div>
            </div>
          </ScrollOverlay>

          {shouldShowTableOfContents && (
            <TableOfContents
              className={styles.tableOfContentsSlot}
              items={tocHeadings}
              activeItemId={activeHeadingId}
              onItemSelect={handleTocItemSelect}
            />
          )}
        </div>
      </div>
    );
  }

  return (
    <LexicalComposer initialConfig={config}>
      <div className={`${styles.editorWrapper} ${className || ''}`}>
        {editorToolbar && (shouldUseToolbarPortal
          ? toolbarPortalTarget && createPortal(editorToolbar, toolbarPortalTarget)
          : editorToolbar)}
        {showRaw && (
          <RawMarkdownPanel
            markdown={rawMarkdown}
            onMarkdownChange={setRawMarkdown}
            onChange={onChange}
            onSave={onSave}
            editable={editable}
          />
        )}
        <div className={`${styles.editorBody} ${shouldShowTableOfContents ? styles.editorBodyWithToc : ''}`}>
          <ScrollOverlay
            ref={editorContainerRef}
            className={`${styles.editorContainer} ${styles.editorInner}`}
            data-knowledge-editor-scroll="true"
            scrollRight={false}
            verticalOverlayScope={shouldShowTableOfContents ? 'parent' : 'self'}
          >
            {showPageTitle && (
              <div className={styles.pageTitleBlock}>
                {canEditTitle ? (
                  <input
                    type="text"
                    aria-label="Название страницы"
                    defaultValue={pageTitle}
                    onChange={(event) => onTitleChange?.(event.currentTarget.value)}
                    placeholder={pageTitlePlaceholder}
                    className={styles.pageTitleInput}
                  />
                ) : (
                  <h1 className={styles.pageTitleStatic}>{pageTitleFallback}</h1>
                )}
              </div>
            )}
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
            <TabIndentationPlugin />
            <TablePlugin hasCellMerge={true} hasCellBackgroundColor={true} />
            {editable && <TableCellResizerPlugin />}
            <EditablePlugin editable={editable} />
            <SyncPlugin
              onChange={onChange}
              onMarkdownChange={setRawMarkdown}
            />
            {editable && onSave && <SavePlugin onSave={onSave} />}

            <CodeHighlightPlugin />
            {editable && (
              <>
                <MarkdownShortcutsPlugin />
                <FloatingTextFormatToolbarPlugin />
                <ComponentPickerPlugin />
              </>
            )}
          </ScrollOverlay>

          {shouldShowTableOfContents && (
            <TableOfContents
              className={styles.tableOfContentsSlot}
              items={tocHeadings}
              activeItemId={activeHeadingId}
              onItemSelect={handleTocItemSelect}
            />
          )}
        </div>
      </div>
    </LexicalComposer>
  );
};

export default React.memo(KnowledgeEditor);
