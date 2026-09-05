import type {
  PushGlobalEvaluatorContentV1,
  PushGlobalEvaluatorExampleV1,
} from './pushGlobalEvaluatorApi';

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

type NumericExampleKind = Extract<
  PushGlobalEvaluatorExampleV1['kind'],
  'GOOD' | 'BAD' | 'BOUNDARY'
>;

type ParsedExampleReason = {
  kind: NumericExampleKind;
  title: string;
  description: string;
  expectedScore: number;
  expectedReason: string;
};

const EXAMPLE_TABLE_HEADERS: ReadonlyArray<readonly string[]> = [
  [
    'Тип',
    'Входные данные',
    'Ожидаемая оценка',
    'Обоснование',
    'Подтверждающие фрагменты',
  ],
  ['Тип', 'Вход', 'Ожидаемый score', 'Обоснование', 'Evidence'],
];

const EXAMPLE_SECTION_NAMES = new Set([
  'Примеры инструкции',
  'Примеры',
]);

const EXAMPLE_KIND_BY_LABEL: Readonly<Record<string, NumericExampleKind>> = {
  GOOD: 'GOOD',
  BAD: 'BAD',
  BOUNDARY: 'BOUNDARY',
  Корректный: 'GOOD',
  'С нарушением': 'BAD',
  Пограничный: 'BOUNDARY',
};

const EXAMPLE_TABLE_AMBIGUITY_ERROR = 'Нельзя однозначно выбрать раздел с таблицей примеров инструкции.';
const EXAMPLE_TABLE_MATCH_ERROR = 'Строку таблицы примеров нельзя однозначно сопоставить со структурированным примером.';

const headingParts = (line: string): { level: number; name: string } | null => {
  const match = line.match(/^(#{1,6})[ \t]+(.+?)\s*$/u);
  if (!match) return null;
  return {
    level: match[1].length,
    name: match[2].replace(/\s+#+\s*$/u, '').trim(),
  };
};

const unwrapInlineCode = (value: string): string => {
  const trimmed = value.trim();
  const match = trimmed.match(/^`([^`]+)`$/u);
  return match ? match[1].trim() : trimmed;
};

/**
 * Splits one Markdown table row without treating pipes inside inline code or
 * escaped pipes as column boundaries. The table editor emits the same form
 * through its Lexical Markdown transformer.
 */
const splitMarkdownTableRow = (line: string): string[] | null => {
  const trimmed = line.trim();
  if (!trimmed.startsWith('|') || !trimmed.endsWith('|')) return null;

  const body = trimmed.slice(1, -1);
  const cells: string[] = [];
  let current = '';
  let codeRunLength = 0;

  for (let index = 0; index < body.length; index += 1) {
    const character = body[index];

    if (character === '`') {
      let runLength = 1;
      while (body[index + runLength] === '`') runLength += 1;
      if (codeRunLength === 0) {
        codeRunLength = runLength;
      } else if (codeRunLength === runLength) {
        codeRunLength = 0;
      }
      current += body.slice(index, index + runLength);
      index += runLength - 1;
      continue;
    }

    if (character === '\\' && codeRunLength === 0) {
      const next = body[index + 1];
      if (next === '|' || next === '\\' || next === '`') {
        current += next;
        index += 1;
        continue;
      }
    }

    if (character === '|' && codeRunLength === 0) {
      cells.push(current.trim());
      current = '';
      continue;
    }

    current += character;
  }

  if (codeRunLength !== 0) return null;
  cells.push(current.trim());
  return cells;
};

const isExampleTableHeader = (cells: readonly string[]): boolean => {
  const normalized = cells.map(unwrapInlineCode);
  return EXAMPLE_TABLE_HEADERS.some(expected => (
    expected.length === normalized.length
      && expected.every((value, index) => value === normalized[index])
  ));
};

const isTableDivider = (cells: readonly string[]): boolean => (
  cells.length === 5
    && cells.every(cell => /^:?-{3,}:?$/u.test(cell.trim()))
);

// Only Markdown cell padding is removed. Quotes are data and stay exact.
const canonicalTableValue = (value: string): string => value.trim();

const parseExampleInput = (
  value: string,
): { title: string; description: string } | null => {
  const fields = value
    .replace(/\r\n?/gu, '\n')
    .split(/<br\s*\/?>|\n|\\n/giu)
    .map(field => field.trim())
    .filter(Boolean);
  if (fields.length !== 2) return null;

  const parsed = new Map<string, string>();
  for (const field of fields) {
    const match = field.match(
      /^(?:`(title|description)`|(title|description))\s*:\s*(.*)$/iu,
    );
    if (!match) return null;
    const name = (match[1] ?? match[2]).toLowerCase();
    if (parsed.has(name)) return null;
    const fieldValue = canonicalTableValue(match[3]);
    if (!fieldValue) return null;
    parsed.set(name, fieldValue);
  }

  const title = parsed.get('title');
  const description = parsed.get('description');
  return title !== undefined && description !== undefined
    ? { title, description }
    : null;
};

const parseExampleTableRow = (
  cells: readonly string[],
): ParsedExampleReason | null => {
  if (cells.length !== 5) return null;
  const kind = EXAMPLE_KIND_BY_LABEL[unwrapInlineCode(cells[0])];
  if (!kind) return null;
  const input = parseExampleInput(cells[1]);
  if (!input) return null;

  const expectedScore = Number(cells[2].trim());
  if (!Number.isFinite(expectedScore) || expectedScore < 0 || expectedScore > 1) {
    return null;
  }

  const expectedReason = cells[3].trim();
  if (!expectedReason || expectedReason === '—' || expectedReason === '-') {
    return null;
  }

  return {
    ...input,
    kind,
    expectedScore,
    expectedReason,
  };
};

const exampleSection = (
  markdown: string,
): { lines: string[]; ambiguous: boolean } | null => {
  const lines = markdown.replace(/\r\n?/gu, '\n').split('\n');
  const starts = lines.flatMap((line, index) => {
    const heading = headingParts(line);
    return heading && EXAMPLE_SECTION_NAMES.has(heading.name)
      ? [{ index, ...heading }]
      : [];
  });
  if (starts.length === 0) return null;
  if (starts.length > 1) return { lines: [], ambiguous: true };

  const start = starts[0];
  const end = lines.findIndex((line, index) => {
    if (index <= start.index) return false;
    const heading = headingParts(line);
    return heading !== null && heading.level <= start.level;
  });
  return {
    lines: lines.slice(start.index + 1, end < 0 ? lines.length : end),
    ambiguous: false,
  };
};

const parseExampleReasonTable = (
  markdown: string,
): ParsedExampleReason[] | null => {
  const section = exampleSection(markdown);
  if (!section) return null;
  if (section.ambiguous) throw new Error(EXAMPLE_TABLE_AMBIGUITY_ERROR);

  const candidates: ParsedExampleReason[][] = [];
  for (let index = 0; index < section.lines.length; index += 1) {
    const header = splitMarkdownTableRow(section.lines[index]);
    if (!header || !isExampleTableHeader(header)) continue;

    const divider = splitMarkdownTableRow(section.lines[index + 1] ?? '');
    if (!divider || !isTableDivider(divider)) continue;

    const rows: ParsedExampleReason[] = [];
    let rowIndex = index + 2;
    for (; rowIndex < section.lines.length; rowIndex += 1) {
      const row = splitMarkdownTableRow(section.lines[rowIndex]);
      if (!row) break;
      const parsed = parseExampleTableRow(row);
      if (parsed) rows.push(parsed);
    }
    candidates.push(rows);
    index = rowIndex - 1;
  }

  return candidates.flat();
};

export const syncEvaluatorExampleReasonsFromInstruction = (
  examples: readonly PushGlobalEvaluatorExampleV1[],
  markdown: string,
): PushGlobalEvaluatorExampleV1[] => {
  if (!examples.some(example => (
    (example.kind === 'GOOD' || example.kind === 'BAD' || example.kind === 'BOUNDARY')
      && example.expectedScore !== null
  ))) return [...examples];

  const rows = parseExampleReasonTable(markdown);
  if (!rows || rows.length === 0) return [...examples];

  const matched = new Map<number, string>();
  for (const row of rows) {
    const matches = examples.flatMap((example, index) => (
      example.kind === row.kind
        && example.title === row.title
        && example.description === row.description
        && example.expectedScore === row.expectedScore
        ? [index]
        : []
    ));
    if (matches.length === 0) continue;
    if (matches.length !== 1 || matched.has(matches[0])) {
      throw new Error(EXAMPLE_TABLE_MATCH_ERROR);
    }
    matched.set(matches[0], row.expectedReason);
  }

  return examples.map((example, index) => {
    const expectedReason = matched.get(index);
    return expectedReason === undefined
      ? example
      : { ...example, expectedReason };
  });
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
): string => {
  const configuration = content.rendererConfiguration;
  if (configuration?.promptTemplate.trim()
    === SIMPLE_EVALUATOR_PROMPT_TEMPLATE) {
    return configuration.additionalInstructions ?? content.objective;
  }
  if (configuration?.additionalInstructions?.trim()) {
    return configuration.additionalInstructions;
  }
  if (configuration?.promptTemplate.trim()
    && !configuration.promptTemplate.includes('{{')) {
    return configuration.promptTemplate;
  }
  return content.objective;
};
