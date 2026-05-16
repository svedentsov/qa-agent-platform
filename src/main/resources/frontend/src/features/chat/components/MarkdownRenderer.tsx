import React, { FC, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import ReactMarkdown, { Components } from 'react-markdown';
import remarkGfm from 'remark-gfm';
import { Check, Copy, Download } from 'lucide-react';
import { SourceCitation } from '../../../types';
import { MarkdownSurface, MermaidDiagram } from '../../../components/shared/atoms';
import { TextHighlighter } from '../../../components/TextHighlighter';
import { Tooltip } from '../../../components/Tooltip';
import { ScrollOverlay } from '../../../components/scroll/organisms/ScrollOverlay';
import { CodeBlock } from './CodeBlock';
import styles from './ChatMessage.module.css';

interface MarkdownRendererProps {
  content: string;
  className?: string;
  highlightTerm?: string;
  sources?: SourceCitation[];
  onViewSource?: (source: SourceCitation) => void;
  fallbackContent?: string;
  isNested?: boolean;
}

const InlineCode: FC<{ children: React.ReactNode; highlightTerm: string }> = React.memo(({ children, highlightTerm }) => (
  <code>
    <TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter>
  </code>
));

const getTableRows = (table: HTMLTableElement | null): string[][] => {
  if (!table) {
    return [];
  }

  return Array.from(table.rows).map((row) => (
    Array.from(row.cells).map((cell) => cell.innerText.replace(/\s+/g, ' ').trim())
  ));
};

const copyText = async (text: string): Promise<void> => {
  const textarea = document.createElement('textarea');
  const fallbackCopy = () => {
    textarea.value = text;
    textarea.setAttribute('readonly', '');
    textarea.style.position = 'fixed';
    textarea.style.left = '-9999px';
    document.body.appendChild(textarea);
    textarea.select();
    document.execCommand('copy');
    document.body.removeChild(textarea);
  };

  if (navigator.clipboard?.writeText) {
    try {
      await navigator.clipboard.writeText(text);
      return;
    } catch {
      fallbackCopy();
      return;
    }
  }

  fallbackCopy();
};

const escapeCsvCell = (value: string): string => {
  const normalized = value.replace(/\r?\n/g, ' ');
  return /[",\n]/.test(normalized) ? `"${normalized.replace(/"/g, '""')}"` : normalized;
};

interface MarkdownTableFrameProps extends React.TableHTMLAttributes<HTMLTableElement> {
  children: React.ReactNode;
}

const TABLE_SHADOW_THRESHOLD = 1;
const TABLE_PIPE_PLACEHOLDER = '\uE000';

const decodeMarkdownText = (value: string): string => value.replaceAll(TABLE_PIPE_PLACEHOLDER, '|');

const replaceTablePipes = (value: string): string => value.replace(/\|/g, TABLE_PIPE_PLACEHOLDER);

const splitTableRowOutsideCode = (line: string): string[] | null => {
  const trimmed = line.trim();
  if (!trimmed.startsWith('|')) {
    return null;
  }

  const body = trimmed.endsWith('|') ? trimmed.slice(1, -1) : trimmed.slice(1);
  const cells: string[] = [];
  let current = '';
  let codeRunLength = 0;

  for (let index = 0; index < body.length; index += 1) {
    const char = body[index];

    if (char === '`') {
      let runLength = 1;
      while (body[index + runLength] === '`') {
        runLength += 1;
      }

      if (codeRunLength === 0) {
        codeRunLength = runLength;
      } else if (runLength === codeRunLength) {
        codeRunLength = 0;
      }

      current += body.slice(index, index + runLength);
      index += runLength - 1;
      continue;
    }

    if (char === '|' && codeRunLength === 0) {
      cells.push(current);
      current = '';
      continue;
    }

    current += char;
  }

  cells.push(current);
  return cells;
};

const isTableSeparatorCells = (cells: string[]): boolean => (
  cells.length > 0 && cells.every((cell) => /^:?-{3,}:?$/.test(cell.trim()))
);

const isComparisonTableHeader = (line: string): boolean => {
  const cells = splitTableRowOutsideCode(line);
  if (!cells || cells.length !== 2) {
    return false;
  }

  return cells[0].trim().toLowerCase() === 'raw markdown'
    && cells[1].trim().toLowerCase() === 'rendered';
};

const normalizeComparisonTables = (markdown: string): string => {
  const lines = markdown.replace(/\r\n?/g, '\n').split('\n');
  let insideComparisonTable = false;

  return lines.map((line) => {
    if (isComparisonTableHeader(line)) {
      insideComparisonTable = true;
      return line;
    }

    if (!insideComparisonTable) {
      return line;
    }

    const cells = splitTableRowOutsideCode(line);
    if (!cells) {
      insideComparisonTable = false;
      return line;
    }

    if (isTableSeparatorCells(cells)) {
      return line;
    }

    if (cells.length <= 2) {
      return line;
    }

    const rawCell = replaceTablePipes(cells[0].trim());
    const renderedCell = replaceTablePipes(cells.slice(1).join('|').trim());
    return `| ${rawCell} | ${renderedCell} |`;
  }).join('\n');
};

const normalizeMarkdownPreviewText = (text: string): string => decodeMarkdownText(text)
  .replace(/\r\n?/g, '\n')
  .replace(/<br\s*\/?>/gi, '\n')
  .replace(/(\[\^[^\]]+])\s*\|\s*(\[\^[^\]]+]:)/g, '$1\n$2')
  .replace(/\\n/g, '\n')
  .replace(/\\\|/g, '|');

const getPlainTextChildren = (children: React.ReactNode): string | null => {
  const childArray = React.Children.toArray(children);
  if (!childArray.length) {
    return '';
  }

  if (!childArray.every((child) => typeof child === 'string' || typeof child === 'number')) {
    return null;
  }

  return childArray.map(String).join('');
};

const hasBlockMarkdown = (text: string): boolean => {
  const normalized = normalizeMarkdownPreviewText(text).trim();
  return /^#{1,6}\s+/m.test(normalized)
    || /^[-*+]\s+\[[ xX]\]\s+/m.test(normalized)
    || /^[-*+]\s+/m.test(normalized)
    || /^\d+[.)]\s+/m.test(normalized)
    || /^>\s?/m.test(normalized)
    || /^```/m.test(normalized)
    || /^\|.+\|/m.test(normalized)
    || /^\[\^[^\]]+\]:/m.test(normalized)
    || /\[\^[^\]]+]\n\[\^[^\]]+]:/m.test(normalized)
    || /^:::\s*\w+/m.test(normalized)
    || /^<details\b/i.test(normalized)
    || /^<div\b/i.test(normalized);
};

const hasInlineMarkdown = (text: string): boolean => {
  const normalized = normalizeMarkdownPreviewText(text).trim();
  return /!\[[^\]]*]\([^)]+\)/.test(normalized)
    || /\[[^\]]+]\([^)]+\)/.test(normalized)
    || /^https?:\/\/\S+$/i.test(normalized)
    || /<(?:sup|sub|kbd|mark|code|img|br)\b/i.test(normalized)
    || /^\[\^[^\]]+\]$/.test(normalized);
};

const shouldRenderNestedMarkdown = (text: string): boolean => hasBlockMarkdown(text) || hasInlineMarkdown(text);

const sanitizeUrl = (value?: string | null): string | undefined => {
  if (!value) {
    return undefined;
  }

  const trimmed = value.trim();
  if (!trimmed) {
    return undefined;
  }

  if (/^(?:javascript|vbscript|data:text\/html)/i.test(trimmed)) {
    return undefined;
  }

  return trimmed;
};

const parseHtmlAttribute = (html: string, attribute: string): string | undefined => {
  const regex = new RegExp(`${attribute}\\s*=\\s*(?:"([^"]*)"|'([^']*)'|([^\\s>]+))`, 'i');
  const match = regex.exec(html);
  return match?.[1] ?? match?.[2] ?? match?.[3];
};

const parseSafeStyle = (styleValue?: string): React.CSSProperties | undefined => {
  if (!styleValue) {
    return undefined;
  }

  const allowedProperties = new Set([
    'border',
    'border-color',
    'border-radius',
    'border-style',
    'border-width',
    'color',
    'background',
    'background-color',
    'font-weight',
    'font-style',
    'margin',
    'margin-left',
    'margin-right',
    'margin-top',
    'margin-bottom',
    'padding',
    'padding-left',
    'padding-right',
    'padding-top',
    'padding-bottom',
    'text-align',
  ]);
  const style: Record<string, string> = {};

  styleValue.split(';').forEach((declaration) => {
    const [rawProperty, ...rawValueParts] = declaration.split(':');
    const property = rawProperty?.trim().toLowerCase();
    const value = rawValueParts.join(':').trim();
    if (!property || !value || !allowedProperties.has(property) || /url\s*\(|expression\s*\(/i.test(value)) {
      return;
    }

    const camelProperty = property.replace(/-([a-z])/g, (_, letter: string) => letter.toUpperCase());
    style[camelProperty] = value;
  });

  return Object.keys(style).length > 0 ? style as React.CSSProperties : undefined;
};

const stripHtmlTags = (html: string): string => html.replace(/<[^>]+>/g, '').trim();

const getAdmonitionTitle = (type: string, explicitTitle?: string): string => {
  if (explicitTitle?.trim()) {
    return explicitTitle.trim();
  }

  const normalized = type.toLowerCase();
  const labels: Record<string, string> = {
    danger: 'Danger',
    info: 'Info',
    note: 'Note',
    tip: 'Tip',
    warning: 'Warning',
  };
  return labels[normalized] ?? type;
};

interface MarkdownRendererOptions {
  highlightTerm: string;
  sources?: SourceCitation[];
  onViewSource?: (source: SourceCitation) => void;
}

const NestedMarkdown: FC<MarkdownRendererOptions & { content: string }> = ({
  content,
  highlightTerm,
  sources,
  onViewSource,
}) => (
  <MarkdownRenderer
    className={styles.markdownNestedSurface}
    content={normalizeMarkdownPreviewText(content)}
    highlightTerm={highlightTerm}
    sources={sources}
    onViewSource={onViewSource}
    isNested
  />
);

const AdmonitionBlock: FC<MarkdownRendererOptions & { type: string; title?: string; children: string }> = ({
  type,
  title,
  children,
  highlightTerm,
  sources,
  onViewSource,
}) => {
  const normalizedType = type.toLowerCase();
  return (
    <aside className={styles.markdownAdmonition} data-type={normalizedType}>
      <div className={styles.markdownAdmonitionTitle}>
        <TextHighlighter highlight={highlightTerm}>{getAdmonitionTitle(type, title)}</TextHighlighter>
      </div>
      <NestedMarkdown
        content={children}
        highlightTerm={highlightTerm}
        sources={sources}
        onViewSource={onViewSource}
      />
    </aside>
  );
};

const parseAdmonitionBlock = (text: string): { type: string; title?: string; body: string } | null => {
  const normalized = normalizeMarkdownPreviewText(text).trim();
  const match = /^:::\s*([a-zA-Z][\w-]*)(?:[ \t]+([^\n]+))?\n([\s\S]*?)\n?:::\s*$/.exec(normalized);
  if (!match) {
    return null;
  }

  return {
    type: match[1],
    title: match[2],
    body: match[3],
  };
};

const updateTableShadowState = (frame: HTMLDivElement | null, scrollArea: HTMLDivElement | null) => {
  if (!frame || !scrollArea) {
    return;
  }

  const maxScrollLeft = scrollArea.scrollWidth - scrollArea.clientWidth;
  const hasHorizontalOverflow = maxScrollLeft > TABLE_SHADOW_THRESHOLD;
  const showLeftShadow = hasHorizontalOverflow && scrollArea.scrollLeft > TABLE_SHADOW_THRESHOLD;
  const showRightShadow = hasHorizontalOverflow && scrollArea.scrollLeft < maxScrollLeft - TABLE_SHADOW_THRESHOLD;

  frame.toggleAttribute('data-overflow-left', showLeftShadow);
  frame.toggleAttribute('data-overflow-right', showRightShadow);
};

const MarkdownTableFrame: FC<MarkdownTableFrameProps> = React.memo(({ children, ...tableProps }) => {
  const frameRef = useRef<HTMLDivElement>(null);
  const scrollAreaRef = useRef<HTMLDivElement>(null);
  const tableRef = useRef<HTMLTableElement>(null);
  const [isCopied, setIsCopied] = useState(false);

  const updateShadowState = useCallback(() => {
    updateTableShadowState(frameRef.current, scrollAreaRef.current);
  }, []);

  useEffect(() => {
    const frame = frameRef.current;
    const scrollArea = scrollAreaRef.current;
    if (!frame || !scrollArea) {
      return;
    }

    let frameId: number | null = null;
    const scheduleUpdate = () => {
      if (frameId !== null) {
        return;
      }

      frameId = window.requestAnimationFrame(() => {
        frameId = null;
        updateShadowState();
      });
    };

    const resizeObserver = typeof ResizeObserver !== 'undefined' ? new ResizeObserver(scheduleUpdate) : null;
    scheduleUpdate();
    scrollArea.addEventListener('scroll', scheduleUpdate, { passive: true });
    window.addEventListener('resize', scheduleUpdate);
    resizeObserver?.observe(scrollArea);
    if (tableRef.current) {
      resizeObserver?.observe(tableRef.current);
    }

    return () => {
      scrollArea.removeEventListener('scroll', scheduleUpdate);
      window.removeEventListener('resize', scheduleUpdate);
      resizeObserver?.disconnect();
      if (frameId !== null) {
        window.cancelAnimationFrame(frameId);
      }
    };
  }, [updateShadowState]);

  const handleCopy = async () => {
    const rows = getTableRows(tableRef.current);
    if (!rows.length) {
      return;
    }

    await copyText(rows.map((row) => row.join('\t')).join('\n'));
    setIsCopied(true);
    setTimeout(() => setIsCopied(false), 2000);
  };

  const handleDownload = () => {
    const rows = getTableRows(tableRef.current);
    if (!rows.length) {
      return;
    }

    const csv = rows.map((row) => row.map(escapeCsvCell).join(',')).join('\n');
    const blob = new Blob([csv], { type: 'text/csv;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = 'markdown-table.csv';
    document.body.appendChild(link);
    link.click();
    document.body.removeChild(link);
    URL.revokeObjectURL(url);
  };

  const CopyIcon = isCopied ? Check : Copy;

  return (
    <div ref={frameRef} className={styles.markdownTableFrame}>
      <div className={styles.markdownTableActions}>
        <Tooltip content={isCopied ? 'Скопировано!' : 'Скопировать таблицу'} position="top">
          <button
            type="button"
            className={styles.markdownTableActionButton}
            onClick={handleCopy}
            aria-label={isCopied ? 'Скопировано' : 'Скопировать таблицу'}
            aria-live="polite"
          >
            <CopyIcon size={16} strokeWidth={1.8} aria-hidden="true" />
          </button>
        </Tooltip>
        <Tooltip content="Скачать CSV" position="top">
          <button
            type="button"
            className={styles.markdownTableActionButton}
            onClick={handleDownload}
            aria-label="Скачать CSV"
          >
            <Download size={16} strokeWidth={1.8} aria-hidden="true" />
          </button>
        </Tooltip>
      </div>
      <ScrollOverlay
        ref={scrollAreaRef}
        className={styles.markdownTableScroll}
        hideVerticalScrollbar
        horizontalOverlayOffsetX={5}
        routeVerticalWheelToAncestor
        scrollRight={false}
      >
        <table {...tableProps} ref={tableRef}>
          {children}
        </table>
      </ScrollOverlay>
    </div>
  );
});

const CitationBadge: FC<{
  citationId: string;
  sources: SourceCitation[] | undefined;
  onViewSource?: (source: SourceCitation) => void;
}> = ({ citationId, sources, onViewSource }) => {
  const sourceIndex = sources?.findIndex((source) => source.chunkId === citationId);
  const source = sourceIndex !== undefined && sourceIndex !== -1 ? sources![sourceIndex] : null;

  if (!source) {
    return <span className={`${styles.citationBadge} ${styles.citationBadgeUnknown}`} title={`Источник ${citationId} не найден`}>?</span>;
  }

  const handleClick = (event: React.MouseEvent) => {
    event.preventDefault();
    event.stopPropagation();
    onViewSource?.(source);
  };

  return (
    <button
      className={styles.citationBadge}
      onClick={handleClick}
      title={source.sourceName}
    >
      {sourceIndex! + 1}
    </button>
  );
};

const splitTextWithCitations = (
  text: string,
  sources: SourceCitation[] | undefined,
  onViewSource?: (source: SourceCitation) => void,
): React.ReactNode[] => {
  const regex = /\[\[(.*?)\]\]/g;
  const parts: React.ReactNode[] = [];
  let lastIndex = 0;
  let match;

  while ((match = regex.exec(text)) !== null) {
    if (match.index > lastIndex) {
      parts.push(
        <React.Fragment key={`text-${lastIndex}`}>
          {text.substring(lastIndex, match.index)}
        </React.Fragment>,
      );
    }

    const citationId = match[1];
    parts.push(
      <CitationBadge
        key={`${citationId}-${match.index}`}
        citationId={citationId}
        sources={sources}
        onViewSource={onViewSource}
      />,
    );

    lastIndex = regex.lastIndex;
  }

  if (lastIndex < text.length) {
    parts.push(
      <React.Fragment key={`text-${lastIndex}`}>
        {text.substring(lastIndex)}
      </React.Fragment>,
    );
  }

  return parts;
};

type MarkdownSegment =
  | { type: 'markdown'; content: string }
  | { type: 'html'; content: string }
  | { type: 'admonition'; content: string };

const getClosingHtmlTag = (line: string): string | null => {
  const match = /^<(details|div)\b/i.exec(line.trim());
  return match ? `</${match[1].toLowerCase()}>` : null;
};

const splitMarkdownSegments = (markdown: string): MarkdownSegment[] => {
  const lines = markdown.split('\n');
  const segments: MarkdownSegment[] = [];
  const markdownBuffer: string[] = [];

  const flushMarkdown = () => {
    const content = markdownBuffer.join('\n');
    markdownBuffer.length = 0;
    if (content.trim()) {
      segments.push({ type: 'markdown', content });
    }
  };

  for (let index = 0; index < lines.length; index += 1) {
    const line = lines[index];
    const trimmed = line.trim();
    const closingTag = getClosingHtmlTag(trimmed);

    if (closingTag) {
      flushMarkdown();
      const htmlLines = [line];
      while (!htmlLines.join('\n').toLowerCase().includes(closingTag) && index + 1 < lines.length) {
        index += 1;
        htmlLines.push(lines[index]);
      }
      segments.push({ type: 'html', content: htmlLines.join('\n') });
      continue;
    }

    if (/^:::\s*[a-zA-Z][\w-]*/.test(trimmed)) {
      flushMarkdown();
      const admonitionLines = [line];
      while (index + 1 < lines.length) {
        index += 1;
        admonitionLines.push(lines[index]);
        if (lines[index].trim() === ':::') {
          break;
        }
      }
      segments.push({ type: 'admonition', content: admonitionLines.join('\n') });
      continue;
    }

    markdownBuffer.push(line);
  }

  flushMarkdown();
  return segments;
};

const renderInlineText = (
  text: string,
  { highlightTerm, sources, onViewSource }: MarkdownRendererOptions,
): React.ReactNode => (
  <TextHighlighter highlight={highlightTerm}>
    {splitTextWithCitations(decodeMarkdownText(text), sources, onViewSource)}
  </TextHighlighter>
);

const renderSafeHtmlElement = (
  html: string,
  options: MarkdownRendererOptions,
  key: React.Key,
): React.ReactNode | null => {
  const normalized = html.trim();
  const detailsMatch = /^<details\b[^>]*>\s*<summary\b[^>]*>([\s\S]*?)<\/summary>([\s\S]*?)<\/details>$/i.exec(normalized);
  if (detailsMatch) {
    return (
      <details key={key} className={styles.markdownDetails}>
        <summary>{renderInlineText(stripHtmlTags(detailsMatch[1]), options)}</summary>
        <NestedMarkdown
          content={detailsMatch[2]}
          highlightTerm={options.highlightTerm}
          sources={options.sources}
          onViewSource={options.onViewSource}
        />
      </details>
    );
  }

  const divMatch = /^<div\b([^>]*)>([\s\S]*?)<\/div>$/i.exec(normalized);
  if (divMatch) {
    const classValue = parseHtmlAttribute(divMatch[1], 'class');
    const alignValue = parseHtmlAttribute(divMatch[1], 'align');
    const isCentered = /\bcenter\b/i.test(classValue ?? '') || alignValue?.toLowerCase() === 'center';
    const htmlClassName = [
      styles.markdownHtmlBlock,
      isCentered ? styles.markdownAlignCenter : '',
    ].filter(Boolean).join(' ');

    return (
      <div
        key={key}
        className={htmlClassName}
        style={parseSafeStyle(parseHtmlAttribute(divMatch[1], 'style'))}
      >
        {renderSupportedHtmlFragments(divMatch[2], options) ?? (
          <NestedMarkdown
            content={divMatch[2]}
            highlightTerm={options.highlightTerm}
            sources={options.sources}
            onViewSource={options.onViewSource}
          />
        )}
      </div>
    );
  }

  const imgMatch = /^<img\b([^>]*)\/?>$/i.exec(normalized);
  if (imgMatch) {
    const src = sanitizeUrl(parseHtmlAttribute(imgMatch[1], 'src'));
    if (!src) {
      return null;
    }

    return (
      <img
        key={key}
        src={src}
        alt={parseHtmlAttribute(imgMatch[1], 'alt') ?? ''}
        title={parseHtmlAttribute(imgMatch[1], 'title')}
        loading="lazy"
        decoding="async"
      />
    );
  }

  const inlineMatch = /^<(sup|sub|kbd|mark|code)\b[^>]*>([\s\S]*?)<\/\1>$/i.exec(normalized);
  if (inlineMatch) {
    const tagName = inlineMatch[1].toLowerCase();
    const content = stripHtmlTags(inlineMatch[2]);
    switch (tagName) {
      case 'sup':
        return <sup key={key}>{renderInlineText(content, options)}</sup>;
      case 'sub':
        return <sub key={key}>{renderInlineText(content, options)}</sub>;
      case 'kbd':
        return <kbd key={key}>{renderInlineText(content, options)}</kbd>;
      case 'mark':
        return <mark key={key}>{renderInlineText(content, options)}</mark>;
      case 'code':
        return <InlineCode key={key} highlightTerm={options.highlightTerm}>{content}</InlineCode>;
      default:
        return null;
    }
  }

  if (/^<br\s*\/?>$/i.test(normalized)) {
    return <br key={key} />;
  }

  return null;
};

const renderSupportedHtmlFragments = (
  text: string,
  options: MarkdownRendererOptions,
): React.ReactNode[] | null => {
  const decoded = decodeMarkdownText(text);
  const htmlRegex = /<details\b[\s\S]*?<\/details>|<div\b[\s\S]*?<\/div>|<(?:sup|sub|kbd|mark|code)\b[\s\S]*?<\/(?:sup|sub|kbd|mark|code)>|<img\b[^>]*\/?>|<br\s*\/?>/gi;
  const fragments: React.ReactNode[] = [];
  let lastIndex = 0;
  let match: RegExpExecArray | null;

  while ((match = htmlRegex.exec(decoded)) !== null) {
    if (match.index > lastIndex) {
      const textBefore = decoded.slice(lastIndex, match.index);
      if (textBefore) {
        fragments.push(
          <React.Fragment key={`text-${lastIndex}`}>
            {renderInlineText(textBefore, options)}
          </React.Fragment>,
        );
      }
    }

    const htmlNode = renderSafeHtmlElement(match[0], options, `html-${match.index}`);
    fragments.push(htmlNode ?? renderInlineText(match[0], options));
    lastIndex = htmlRegex.lastIndex;
  }

  if (lastIndex < decoded.length) {
    fragments.push(
      <React.Fragment key={`text-${lastIndex}`}>
        {renderInlineText(decoded.slice(lastIndex), options)}
      </React.Fragment>,
    );
  }

  return fragments.length > 0 ? fragments : null;
};

const renderParagraphChildren = (
  children: React.ReactNode,
  options: MarkdownRendererOptions,
): React.ReactNode => {
  const plainText = getPlainTextChildren(children);
  if (plainText !== null) {
    const admonition = parseAdmonitionBlock(plainText);
    if (admonition) {
      return (
        <AdmonitionBlock
          type={admonition.type}
          title={admonition.title}
          highlightTerm={options.highlightTerm}
          sources={options.sources}
          onViewSource={options.onViewSource}
        >
          {admonition.body}
        </AdmonitionBlock>
      );
    }

    const htmlFragments = renderSupportedHtmlFragments(plainText, options);
    if (htmlFragments) {
      return htmlFragments;
    }

    return renderInlineText(plainText, options);
  }

  return <TextHighlighter highlight={options.highlightTerm}>{children}</TextHighlighter>;
};

const MarkdownTableCellContent: FC<MarkdownRendererOptions & { children: React.ReactNode }> = ({
  children,
  highlightTerm,
  sources,
  onViewSource,
}) => {
  const plainText = getPlainTextChildren(children);
  if (plainText !== null && shouldRenderNestedMarkdown(plainText)) {
    return (
      <NestedMarkdown
        content={plainText}
        highlightTerm={highlightTerm}
        sources={sources}
        onViewSource={onViewSource}
      />
    );
  }

  return <>{renderParagraphChildren(children, { highlightTerm, sources, onViewSource })}</>;
};

export const MarkdownRenderer: FC<MarkdownRendererProps> = React.memo(({
  content,
  className,
  highlightTerm = '',
  sources,
  onViewSource,
  fallbackContent = '',
  isNested = false,
}) => {
  const normalizedContent = useMemo(
    () => normalizeComparisonTables(content || fallbackContent),
    [content, fallbackContent],
  );
  const markdownSegments = useMemo(() => splitMarkdownSegments(normalizedContent), [normalizedContent]);

  const markdownComponents: Components = useMemo(() => ({
    p: ({ children }) => {
      const renderedChildren = renderParagraphChildren(children, { highlightTerm, sources, onViewSource });
      const plainText = getPlainTextChildren(children);
      if (plainText !== null && (parseAdmonitionBlock(plainText) || /^<(?:details|div)\b/i.test(normalizeMarkdownPreviewText(plainText).trim()))) {
        return <>{renderedChildren}</>;
      }

      return <p>{renderedChildren}</p>;
    },
    li: ({ children }) => <li>{renderParagraphChildren(children, { highlightTerm, sources, onViewSource })}</li>,
    h1: ({ children }) => <h1><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></h1>,
    h2: ({ children }) => <h2><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></h2>,
    h3: ({ children }) => <h3><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></h3>,
    h4: ({ children }) => <h4><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></h4>,
    h5: ({ children }) => <h5><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></h5>,
    h6: ({ children }) => <h6><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></h6>,
    pre: ({ children }) => <>{children}</>,
    code: ({ className: codeClassName, children }) => {
      const codeText = decodeMarkdownText(String(children)).replace(/\n$/, '');
      const match = /language-([^\s]+)/.exec(codeClassName || '');
      if (match?.[1]?.toLowerCase() === 'mermaid') {
        return <MermaidDiagram chart={codeText} />;
      }
      if (match || codeText.includes('\n')) {
        return <CodeBlock language={match?.[1] ?? 'text'} highlightTerm={highlightTerm}>{codeText}</CodeBlock>;
      }
      return <InlineCode highlightTerm={highlightTerm}>{codeText}</InlineCode>;
    },
    table: ({ children, node, ...tableProps }) => {
      void node;
      return <MarkdownTableFrame {...tableProps}>{children}</MarkdownTableFrame>;
    },
    th: ({ children, node, ...cellProps }) => {
      void node;
      return (
        <th {...cellProps}>
          <MarkdownTableCellContent highlightTerm={highlightTerm} sources={sources} onViewSource={onViewSource}>
            {children}
          </MarkdownTableCellContent>
        </th>
      );
    },
    td: ({ children, node, ...cellProps }) => {
      void node;
      return (
        <td {...cellProps}>
          <MarkdownTableCellContent highlightTerm={highlightTerm} sources={sources} onViewSource={onViewSource}>
            {children}
          </MarkdownTableCellContent>
        </td>
      );
    },
    a: ({ children, href, node, ...anchorProps }) => {
      void node;
      const safeHref = sanitizeUrl(href);
      const isExternal = Boolean(safeHref && /^https?:\/\//i.test(safeHref));
      return (
        <a
          {...anchorProps}
          href={safeHref}
          target={isExternal ? '_blank' : undefined}
          rel={isExternal ? 'noopener noreferrer' : undefined}
        >
          <TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter>
        </a>
      );
    },
    img: ({ src, alt, title, node }) => {
      void node;
      const safeSrc = sanitizeUrl(src);
      if (!safeSrc) {
        return null;
      }

      return <img src={safeSrc} alt={alt ?? ''} title={title} loading="lazy" decoding="async" />;
    },
    input: ({ type, checked, node, ...inputProps }) => {
      void node;
      if (type === 'checkbox') {
        return (
          <input
            {...inputProps}
            type="checkbox"
            checked={Boolean(checked)}
            readOnly
            disabled
            className={styles.markdownTaskCheckbox}
          />
        );
      }

      return <input {...inputProps} type={type} readOnly disabled />;
    },
  }), [highlightTerm, onViewSource, sources]);

  const rendererOptions = { highlightTerm, sources, onViewSource };

  return (
    <MarkdownSurface className={`${isNested ? styles.markdownNestedRoot : ''} ${className ?? ''}`.trim()}>
      {markdownSegments.map((segment, index) => {
        if (segment.type === 'html') {
          return (
            <React.Fragment key={`${segment.type}-${index}`}>
              {renderSupportedHtmlFragments(segment.content, rendererOptions) ?? renderInlineText(segment.content, rendererOptions)}
            </React.Fragment>
          );
        }

        if (segment.type === 'admonition') {
          const admonition = parseAdmonitionBlock(segment.content);
          if (admonition) {
            return (
              <AdmonitionBlock
                key={`${segment.type}-${index}`}
                type={admonition.type}
                title={admonition.title}
                highlightTerm={highlightTerm}
                sources={sources}
                onViewSource={onViewSource}
              >
                {admonition.body}
              </AdmonitionBlock>
            );
          }
        }

        return (
          <ReactMarkdown key={`${segment.type}-${index}`} remarkPlugins={[remarkGfm]} components={markdownComponents}>
            {segment.content}
          </ReactMarkdown>
        );
      })}
    </MarkdownSurface>
  );
});

export default MarkdownRenderer;
