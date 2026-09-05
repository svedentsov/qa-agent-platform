/**
 * Основной компонент WYSIWYG редактора для Базы знаний.
 * Использует Lexical 0.21.0 с классическим Plugin API.
 */
import React, { FC, useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { LexicalComposer } from '@lexical/react/LexicalComposer';
import { ContentEditable } from '@lexical/react/LexicalContentEditable';
import { useLexicalComposerContext } from '@lexical/react/LexicalComposerContext';
import { LexicalErrorBoundary } from '@lexical/react/LexicalErrorBoundary';
import { RichTextPlugin } from '@lexical/react/LexicalRichTextPlugin';
import { HistoryPlugin } from '@lexical/react/LexicalHistoryPlugin';
import { TabIndentationPlugin } from '@lexical/react/LexicalTabIndentationPlugin';
import { TablePlugin } from '@lexical/react/LexicalTablePlugin';
import { ListPlugin } from '@lexical/react/LexicalListPlugin';
import { CheckListPlugin } from '@lexical/react/LexicalCheckListPlugin';
import { LinkPlugin } from '@lexical/react/LexicalLinkPlugin';
import {
  $setSelection,
  type Klass,
  type LexicalEditor,
  type LexicalNode,
} from 'lexical';
import type { Transformer } from '@lexical/markdown';
import { TableNode, TableCellNode, TableRowNode } from '@lexical/table';
import { CodeNode, CodeHighlightNode } from '@lexical/code';
import { ListNode, ListItemNode } from '@lexical/list';
import { HeadingNode, QuoteNode } from '@lexical/rich-text';
import { LinkNode, AutoLinkNode } from '@lexical/link';

import {
  HorizontalRuleNode,
  ImageNode,
  MermaidNode,
} from './nodes';
import theme from './theme';
import EditorToolbar, { type EditorToolbarDensity } from './EditorToolbar';
import { ScrollOverlay } from '../../../../components/scroll';
import { MARKDOWN_SURFACE_CLASS } from '../../../../components/shared/atoms';
import { MarkdownRenderer } from '../../../chat/components/MarkdownRenderer';
import chatViewStyles from '../../../../components/markdown/ChatMarkdownView.module.css';
import {
  TableOfContents,
  type TableOfContentsItemSelectHandler,
} from '../../../../components/table-of-contents';
import styles from './KnowledgeEditor.module.css';

import { CodeHighlightPlugin } from './plugins/CodeHighlightPlugin';
import { MarkdownShortcutsPlugin } from './plugins/MarkdownShortcutsPlugin';
import { FloatingTextFormatToolbarPlugin } from './plugins/FloatingTextFormatToolbarPlugin';
import { ComponentPickerPlugin } from './plugins/ComponentPickerPlugin';
import TableCellResizerPlugin from './plugins/TableCellResizerPlugin';
import {
  EditablePlugin,
  RawMarkdownPanel,
  SavePlugin,
  SyncPlugin,
  TerminalTableParagraphPlugin,
  UrlMatcherPlugin,
} from './KnowledgeEditorPlugins';
import {
  importMarkdownIntoEditor,
  MARKDOWN_TRANSFORMERS,
  normalizeImportedMarkdownContent,
} from './knowledgeEditorMarkdown';
import {
  EDITOR_SCROLL_CONTAINER_SELECTOR,
  INITIAL_VIEWPORT_RESET_DELAYS_MS,
  TOC_ACTIVE_OFFSET,
  TOC_BOTTOM_EDGE_THRESHOLD,
  TOC_SCROLL_OFFSET,
  type TocHeadingItem,
  areTocHeadingsEqual,
  assignHeadingIds,
  getTocHeadingElements,
  resetScrollContainerToStart,
} from './knowledgeEditorToc';

export { MARKDOWN_TRANSFORMERS } from './knowledgeEditorMarkdown';

export interface KnowledgeEditorProps {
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
  transformMarkdownForVisual?: (markdown: string) => string;
  restoreMarkdownFromVisual?: (markdown: string) => string;
  visualSupplement?: React.ReactNode;
  toolbarDensity?: EditorToolbarDensity;
  toolbarActions?: React.ReactNode;
  heightMode?: 'contained' | 'content';
  stickyToolbar?: boolean;
  autoFocus?: boolean;
  tableClassName?: string;
  enableTableCellResizing?: boolean;
  additionalNodes?: Array<Klass<LexicalNode>>;
  additionalMarkdownTransformers?: Array<Transformer>;
  onEditorReady?: (editor: LexicalEditor | null) => void;
}

const identityMarkdown = (markdown: string): string => markdown;
const NO_ADDITIONAL_NODES: Array<Klass<LexicalNode>> = [];
const NO_ADDITIONAL_MARKDOWN_TRANSFORMERS: Array<Transformer> = [];

const editorConfig = {
  namespace: 'KnowledgeEditor',
  theme,
  onError: (error: Error) => {
    console.error('Ошибка Lexical:', error);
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

const LexicalRootStyleContractPlugin: FC = () => {
  const [editor] = useLexicalComposerContext();

  useLayoutEffect(() => editor.registerRootListener((rootElement) => {
    rootElement?.removeAttribute('style');
  }), [editor]);

  return null;
};

const LexicalEditorReadyPlugin: FC<{
  onEditorReady?: (editor: LexicalEditor | null) => void;
}> = ({ onEditorReady }) => {
  const [editor] = useLexicalComposerContext();

  useEffect(() => {
    onEditorReady?.(editor);
    return () => onEditorReady?.(null);
  }, [editor, onEditorReady]);

  return null;
};

const KnowledgeEditor: FC<KnowledgeEditorProps> = ({
  initialContent = '',
  onChange,
  onSave,
  editable = true,
  className,
  showTableOfContents,
  showPageTitle = true,
  pageTitle = '',
  pageTitlePlaceholder = 'Название страницы',
  canEditTitle = false,
  onTitleChange,
  toolbarPortalTarget,
  transformMarkdownForVisual = identityMarkdown,
  restoreMarkdownFromVisual = identityMarkdown,
  visualSupplement,
  toolbarDensity = 'default',
  toolbarActions,
  heightMode = 'contained',
  stickyToolbar = false,
  autoFocus = true,
  tableClassName = 'data-table-document',
  enableTableCellResizing = true,
  additionalNodes = NO_ADDITIONAL_NODES,
  additionalMarkdownTransformers = NO_ADDITIONAL_MARKDOWN_TRANSFORMERS,
  onEditorReady,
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

  const markdownTransformers = useMemo(
    () => additionalMarkdownTransformers.length > 0
      ? [...additionalMarkdownTransformers, ...MARKDOWN_TRANSFORMERS]
      : MARKDOWN_TRANSFORMERS,
    [additionalMarkdownTransformers],
  );

  const config = useMemo(() => ({
    ...editorConfig,
    theme: tableClassName
      ? {
          ...editorConfig.theme,
          table: `${editorConfig.theme.table} ${tableClassName}`,
        }
      : editorConfig.theme,
    nodes: additionalNodes.length > 0
      ? [...editorConfig.nodes, ...additionalNodes]
      : editorConfig.nodes,
    editable,
    editorState: initialContentRef.current || !autoFocus
      ? () => {
          importMarkdownIntoEditor(
            transformMarkdownForVisual(initialContentRef.current),
            markdownTransformers,
          );
          if (!autoFocus) $setSelection(null);
        }
      : undefined,
  }), [
    additionalNodes,
    autoFocus,
    editable,
    markdownTransformers,
    tableClassName,
    transformMarkdownForVisual,
  ]);

  const tableOfContentsEnabled = showTableOfContents ?? !editable;
  const shouldShowTableOfContents = tableOfContentsEnabled && !showRaw && tocHeadings.length > 1;
  const shouldUseToolbarPortal = toolbarPortalTarget !== undefined;
  const editorToolbar = editable ? (
    <EditorToolbar
      showRaw={showRaw}
      onToggleRaw={() => setShowRaw((current) => !current)}
      density={toolbarDensity}
      leadingActions={toolbarActions}
      sticky={stickyToolbar}
    />
  ) : null;
  const pageTitleFallback = pageTitle || pageTitlePlaceholder;
  const wrapperClassName = [
    styles.editorWrapper,
    heightMode === 'content' ? styles.editorWrapperContentHeight : '',
    className || '',
  ].filter(Boolean).join(' ');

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
      <div
        className={`${wrapperClassName} ${styles.viewerWrapper}`}
        data-knowledge-editor-height={heightMode}
        data-knowledge-editor-mode="view"
      >
        <div className={`${styles.editorBody} ${shouldShowTableOfContents ? styles.editorBodyWithToc : ''}`}>
          <ScrollOverlay
            ref={editorContainerRef}
            className={`${chatViewStyles.chatMessageContainer} ${styles.viewerScroll}`}
            data-knowledge-editor-scroll="true"
            hideHorizontalScrollbar
            scrollRight={false}
          >
            <div className={chatViewStyles.messagesWrapper}>
              <div className={chatViewStyles.messageAnchor}>
                <div className={`${chatViewStyles.messageWrapper} ${chatViewStyles.assistant}`} tabIndex={-1}>
                  <div className={chatViewStyles.contentWrapper}>
                    <MarkdownRenderer
                      className={`${chatViewStyles.bubble} ${chatViewStyles.assistantBubble}`}
                      content={transformMarkdownForVisual(rawMarkdown)}
                    />
                    {visualSupplement}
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
      <div
        className={wrapperClassName}
        data-knowledge-editor-height={heightMode}
        data-knowledge-editor-mode="edit"
      >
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
            transformMarkdownForVisual={transformMarkdownForVisual}
            markdownTransformers={markdownTransformers}
          />
        )}
        <div className={`${styles.editorBody} ${shouldShowTableOfContents ? styles.editorBodyWithToc : ''}`}>
          <ScrollOverlay
            ref={editorContainerRef}
            className={`${styles.editorContainer} ${styles.editorInner}`}
            data-knowledge-editor-scroll="true"
            scrollRight={false}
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
            {!showRaw && visualSupplement}
            <LexicalRootStyleContractPlugin />
            <LexicalEditorReadyPlugin onEditorReady={onEditorReady} />
            <HistoryPlugin />
            <ListPlugin />
            <CheckListPlugin />
            <LinkPlugin />
            <UrlMatcherPlugin />
            <TabIndentationPlugin />
            <TablePlugin hasCellMerge={true} hasCellBackgroundColor={true} />
            <TerminalTableParagraphPlugin />
            {editable && enableTableCellResizing && <TableCellResizerPlugin />}
            <EditablePlugin editable={editable} />
            <SyncPlugin
              onChange={onChange}
              onMarkdownChange={setRawMarkdown}
              restoreMarkdownFromVisual={restoreMarkdownFromVisual}
              markdownTransformers={markdownTransformers}
            />
            {editable && onSave && (
              <SavePlugin
                onSave={onSave}
                restoreMarkdownFromVisual={restoreMarkdownFromVisual}
                markdownTransformers={markdownTransformers}
              />
            )}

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
