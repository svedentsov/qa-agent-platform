import type { PushGlobalEvaluatorContentV1 } from './pushGlobalEvaluatorApi';

export type PushEvaluatorProjectReferenceType = NonNullable<
  PushGlobalEvaluatorContentV1['requiredReferenceTypes']
>[number];

export const PUSH_EVALUATOR_PROJECT_REFERENCE_TYPES = [
  'COUNTRY_POLICY',
  'HOLIDAY_POLICY',
  'LEGAL_REFERENCE',
  'EMOJI_COMPATIBILITY_POLICY',
  'PRODUCT_CATALOG',
  'EDITORIAL_LEXICON',
  'PAIN_WORD_LIST',
  'BRAND_DICTIONARY',
  'WORD_REPLACEMENTS',
  'EXCEPTIONS',
  'EMOJI_ALLOWLIST',
] as const satisfies readonly PushEvaluatorProjectReferenceType[];

export const SIMPLE_EVALUATOR_PROMPT_TEMPLATE = '{{additionalInstructions}}';

const REFERENCE_TOKEN = /\{\{\s*reference:([A-Z][A-Z0-9_]*)\s*\}\}/gu;
const VISUAL_REFERENCE_BLOCK = new RegExp(
  [
    '\\[Элемент редактора · [\\s\\S]*?\\]',
    '\\(\\/ai-agent-testing\\/push-quality\\/dictionaries\\?[^)\\r\\n]*',
    '\\bdictionary=([A-Z][A-Z0-9_]*)',
    '(?:\\s+"[^"]*")?\\)',
    '[\\s\\S]*?',
    '\\[⁣\\]\\(#push-evaluator-reference-preview-end\\)',
  ].join(''),
  'gu',
);
const REFERENCE_PREVIEW_ROW_LIMIT = 4;
const VISUAL_REFERENCE_END_MARKER = '[⁣](#push-evaluator-reference-preview-end)';

export type PushEvaluatorReferencePreview = {
  type: PushEvaluatorProjectReferenceType;
  displayName: string;
  description: string;
  version: number;
  entries: ReadonlyArray<{
    term: string;
    value?: string | null;
    note?: string | null;
  }>;
};

export type PushEvaluatorInstructionReferences = {
  referenceTypes: PushEvaluatorProjectReferenceType[];
  unknownTypes: string[];
};

export const evaluatorReferenceToken = (
  type: PushEvaluatorProjectReferenceType,
): string => `{{reference:${type}}}`;

export const evaluatorReferenceDictionaryHref = (
  type: PushEvaluatorProjectReferenceType,
  projectId = '',
): string => {
  const query = new URLSearchParams();
  if (projectId) query.set('projectId', projectId);
  query.set('dictionary', type);
  return `/ai-agent-testing/push-quality/dictionaries?${query.toString()}`;
};

export const formatEvaluatorReferenceEntryCount = (count: number): string => {
  const mod100 = count % 100;
  const mod10 = count % 10;
  const noun = mod100 >= 11 && mod100 <= 14
    ? 'записей'
    : mod10 === 1
      ? 'запись'
      : mod10 >= 2 && mod10 <= 4
        ? 'записи'
        : 'записей';
  return `${count} ${noun}`;
};

const escapeMarkdownTableCell = (value: string | null | undefined): string => {
  if (!value?.trim()) return '—';
  return value
    .replace(/&/gu, '&amp;')
    .replace(/</gu, '&lt;')
    .replace(/>/gu, '&gt;')
    .replace(/\\/gu, '\\\\')
    .replace(/\[/gu, '\\[')
    .replace(/\]/gu, '\\]')
    .replace(/\|/gu, '\\|')
    .replace(/`/gu, '\\`')
    .replace(/\r\n/gu, '<br>')
    .replace(/\r/gu, '<br>')
    .replace(/\n/gu, '<br>');
};

const escapeMarkdownText = (value: string): string => value
  .replace(/&/gu, '&amp;')
  .replace(/</gu, '&lt;')
  .replace(/>/gu, '&gt;')
  .replace(/\\/gu, '\\\\')
  .replace(/\[/gu, '\\[')
  .replace(/\]/gu, '\\]')
  .replace(/\*/gu, '\\*')
  .replace(/_/gu, '\\_')
  .replace(/`/gu, '\\`')
  .replace(/\r\n/gu, '<br>')
  .replace(/\r/gu, '<br>')
  .replace(/\n/gu, '<br>');

const escapeMarkdownLinkLabel = (value: string): string => value
  .replace(/\\/gu, '\\\\')
  .replace(/\[/gu, '\\[')
  .replace(/\]/gu, '\\]');

const referenceStateRow = (
  state: string,
  hasReplacements: boolean,
): string[] => hasReplacements
  ? [`_${state}_`, '—', '—']
  : [`_${state}_`, '—'];

const renderReferenceTable = (
  preview: PushEvaluatorReferencePreview | undefined,
): string => {
  const hasReplacements = preview?.entries.some(
    entry => Boolean(entry.value?.trim()),
  ) ?? false;
  const headers = hasReplacements
    ? ['Значение', 'Замена', 'Комментарий']
    : ['Значение', 'Комментарий'];
  const divider = headers.map(() => '---');
  if (!preview) {
    return [headers, divider, referenceStateRow(
      'Справочник не подключён',
      hasReplacements,
    )]
      .map(row => `| ${row.join(' | ')} |`)
      .join('\n');
  }

  const visibleEntries = preview.entries.slice(0, REFERENCE_PREVIEW_ROW_LIMIT);
  if (visibleEntries.length === 0) {
    return [headers, divider, referenceStateRow(
      'Подходящих записей нет',
      hasReplacements,
    )]
      .map(row => `| ${row.join(' | ')} |`)
      .join('\n');
  }

  const rows = visibleEntries.map(entry => hasReplacements
    ? [
        escapeMarkdownTableCell(entry.term),
        escapeMarkdownTableCell(entry.value),
        escapeMarkdownTableCell(entry.note),
      ]
    : [
        escapeMarkdownTableCell(entry.term),
        escapeMarkdownTableCell(entry.note),
      ]);
  if (preview.entries.length > visibleEntries.length) {
    rows.push(hasReplacements
      ? [
          `_Показано ${visibleEntries.length} из ${preview.entries.length} подходящих записей; таблица неполная_`,
          '—',
          '—',
        ]
      : [
          `_Показано ${visibleEntries.length} из ${preview.entries.length} подходящих записей; таблица неполная_`,
          '—',
        ]);
  }

  return [headers, divider, ...rows]
    .map(row => `| ${row.join(' | ')} |`)
    .join('\n');
};

const renderReferencePromptStructure = (
  referenceType: PushEvaluatorProjectReferenceType,
  preview: PushEvaluatorReferencePreview | undefined,
): string => [
  `### ${escapeMarkdownText(preview?.displayName ?? referenceType)}`,
  '',
  escapeMarkdownText(
    preview?.description ?? 'Опубликованная версия справочника недоступна.',
  ),
  '',
  renderReferenceTable(preview),
].join('\n');

export const renderEvaluatorInstructionForVisualEditor = (
  markdown: string,
  projectId = '',
  referencePreviews: readonly PushEvaluatorReferencePreview[] = [],
): string => markdown.replace(REFERENCE_TOKEN, (token, type: string) => {
  if (!PUSH_EVALUATOR_PROJECT_REFERENCE_TYPES.includes(
    type as PushEvaluatorProjectReferenceType,
  )) return token;

  const referenceType = type as PushEvaluatorProjectReferenceType;
  const href = evaluatorReferenceDictionaryHref(referenceType, projectId);
  const preview = referencePreviews.find(candidate => candidate.type === referenceType);
  const linkedLabel = escapeMarkdownLinkLabel(preview
    ? `${preview.displayName} · текущая v${preview.version} · ${formatEvaluatorReferenceEntryCount(preview.entries.length)}`
    : `${referenceType} · версия не загружена`);
  const link = [
    `[Элемент редактора · ${linkedLabel}]`,
    `(${href} "Открыть справочник; ссылка не входит в запрос модели")`,
  ].join('');
  return [
    link,
    '',
    renderReferencePromptStructure(referenceType, preview),
    '',
    VISUAL_REFERENCE_END_MARKER,
  ].join('\n');
});

export const restoreEvaluatorInstructionFromVisualEditor = (
  markdown: string,
): string => markdown.replace(
  VISUAL_REFERENCE_BLOCK,
  (block, linkedType: string) => (
    PUSH_EVALUATOR_PROJECT_REFERENCE_TYPES.includes(
      linkedType as PushEvaluatorProjectReferenceType,
    )
      ? evaluatorReferenceToken(linkedType as PushEvaluatorProjectReferenceType)
      : block
  ),
);

export const parseEvaluatorInstructionReferences = (
  markdown: string,
): PushEvaluatorInstructionReferences => {
  const known = new Set<PushEvaluatorProjectReferenceType>();
  const unknown = new Set<string>();

  for (const match of markdown.matchAll(REFERENCE_TOKEN)) {
    const value = match[1];
    if (PUSH_EVALUATOR_PROJECT_REFERENCE_TYPES.includes(
      value as PushEvaluatorProjectReferenceType,
    )) {
      known.add(value as PushEvaluatorProjectReferenceType);
    } else {
      unknown.add(value);
    }
  }

  return {
    referenceTypes: [...known].sort(),
    unknownTypes: [...unknown].sort(),
  };
};

export type PushEvaluatorReferenceInsertion = {
  markdown: string;
  selectionStart: number;
  selectionEnd: number;
};

export const insertEvaluatorReference = (
  markdown: string,
  type: PushEvaluatorProjectReferenceType,
  selectionStart?: number,
  selectionEnd?: number,
): PushEvaluatorReferenceInsertion => {
  const token = evaluatorReferenceToken(type);
  const hasExplicitSelection = selectionStart !== undefined;
  const start = Math.max(0, Math.min(selectionStart ?? markdown.length, markdown.length));
  const end = Math.max(start, Math.min(selectionEnd ?? start, markdown.length));
  const separator = hasExplicitSelection || markdown.length === 0 ? '' : '\n\n';
  const insertion = `${separator}${token}`;
  const nextCaret = start + insertion.length;
  return {
    markdown: `${markdown.slice(0, start)}${insertion}${markdown.slice(end)}`,
    selectionStart: nextCaret,
    selectionEnd: nextCaret,
  };
};

/**
 * Converts the legacy prompt renderer's visual bullets and example continuations
 * into regular Markdown without changing any decision-bearing wording.
 */
export const normalizeEvaluatorInstructionMarkdown = (
  markdown: string,
): string => markdown
  .replace(/\r\n?/gu, '\n')
  .split('\n')
  .map((line) => {
    const visualBullet = line.match(/^\s*[•—]\s*(.*)$/u);
    if (visualBullet) return `- ${visualBullet[1]}`;

    const example = line.match(/^\s*(GOOD|BAD|BOUNDARY)(\s*[:—]\s*|\s+)(.*)$/u);
    if (example) return `- **${example[1]}:** ${example[3]}`;

    const exampleContinuation = line.match(/^\s*\|\s*([ce]\..*)$/u);
    if (exampleContinuation) return `  - ${exampleContinuation[1]}`;

    return line;
  })
  .join('\n');

export const instructionFromEvaluatorContent = (
  content: PushGlobalEvaluatorContentV1,
  compiledPrompt: string,
): string => {
  const configuration = content.rendererConfiguration;
  if (configuration?.promptTemplate.trim()
    === SIMPLE_EVALUATOR_PROMPT_TEMPLATE) {
    return configuration.additionalInstructions ?? content.objective;
  }
  return compiledPrompt || content.objective;
};
