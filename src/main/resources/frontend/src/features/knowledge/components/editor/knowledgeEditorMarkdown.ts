import {
  $createParagraphNode,
  $getRoot,
} from 'lexical';
import {
  $convertFromMarkdownString,
  CHECK_LIST,
  CODE,
  ELEMENT_TRANSFORMERS,
  MULTILINE_ELEMENT_TRANSFORMERS,
  TEXT_FORMAT_TRANSFORMERS,
  TEXT_MATCH_TRANSFORMERS,
  type MultilineElementTransformer,
  type Transformer,
} from '@lexical/markdown';
import { $createQuoteNode, $isQuoteNode, QuoteNode } from '@lexical/rich-text';

import {
  $createMermaidNode,
  $isMermaidNode,
  MermaidNode,
} from './nodes';
import { normalizeLanguage } from './plugins/CodeHighlightPlugin';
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

export function normalizeImportedMarkdownContent(content: string): string {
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

export function importMarkdownIntoEditor(
  markdown: string,
  transformers: Array<Transformer> = MARKDOWN_TRANSFORMERS,
): void {
  const root = $getRoot();
  root.clear();

  const normalizedMarkdown = normalizeImportedMarkdownContent(markdown);
  if (normalizedMarkdown.trim()) {
    $convertFromMarkdownString(normalizedMarkdown, transformers);
    root.selectStart();
    return;
  }

  root.append($createParagraphNode());
  root.selectStart();
}
