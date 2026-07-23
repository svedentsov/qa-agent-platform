import { Children } from 'react';
import type { CSSProperties, ReactNode } from 'react';

const TABLE_PIPE_PLACEHOLDER = '\uE000';

export type MarkdownSegment =
  | { type: 'markdown'; content: string }
  | { type: 'html'; content: string }
  | { type: 'admonition'; content: string };

export const decodeMarkdownText = (value: string): string => value.replaceAll(TABLE_PIPE_PLACEHOLDER, '|');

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

export const normalizeComparisonTables = (markdown: string): string => {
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

export const normalizeMarkdownPreviewText = (text: string): string => decodeMarkdownText(text)
  .replace(/\r\n?/g, '\n')
  .replace(/<br\s*\/?>/gi, '\n')
  .replace(/(\[\^[^\]]+])\s*\|\s*(\[\^[^\]]+]:)/g, '$1\n$2')
  .replace(/\\n/g, '\n')
  .replace(/\\\|/g, '|');

export const getPlainTextChildren = (children: ReactNode): string | null => {
  const childArray = Children.toArray(children);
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

export const shouldRenderNestedMarkdown = (text: string): boolean => hasBlockMarkdown(text) || hasInlineMarkdown(text);

const UNSAFE_URL_CODE_POINTS = /[\u0000-\u001F\u007F-\u009F\u00AD\u061C\u200B-\u200F\u202A-\u202E\u2060-\u206F\uFEFF]/u;

export const sanitizeUrl = (value?: string | null): string | undefined => {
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

  let decoded: string;
  try {
    decoded = decodeURI(trimmed);
  } catch {
    return undefined;
  }

  if (UNSAFE_URL_CODE_POINTS.test(trimmed) || UNSAFE_URL_CODE_POINTS.test(decoded)) {
    return undefined;
  }

  return trimmed;
};

export const parseHtmlAttribute = (html: string, attribute: string): string | undefined => {
  const regex = new RegExp(`${attribute}\\s*=\\s*(?:"([^"]*)"|'([^']*)'|([^\\s>]+))`, 'i');
  const match = regex.exec(html);
  return match?.[1] ?? match?.[2] ?? match?.[3];
};

export const parseSafeStyle = (styleValue?: string): CSSProperties | undefined => {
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

  return Object.keys(style).length > 0 ? style as CSSProperties : undefined;
};

export const stripHtmlTags = (html: string): string => html.replace(/<[^>]+>/g, '').trim();

export const getAdmonitionTitle = (type: string, explicitTitle?: string): string => {
  if (explicitTitle?.trim()) {
    return explicitTitle.trim();
  }

  const normalized = type.toLowerCase();
  const labels: Record<string, string> = {
    danger: 'Опасность',
    info: 'Информация',
    note: 'Примечание',
    tip: 'Совет',
    warning: 'Предупреждение',
  };
  return labels[normalized] ?? type;
};

export const parseAdmonitionBlock = (text: string): { type: string; title?: string; body: string } | null => {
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

const getClosingHtmlTag = (line: string): string | null => {
  const match = /^<(details|div)\b/i.exec(line.trim());
  return match ? `</${match[1].toLowerCase()}>` : null;
};

export const splitMarkdownSegments = (markdown: string): MarkdownSegment[] => {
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
