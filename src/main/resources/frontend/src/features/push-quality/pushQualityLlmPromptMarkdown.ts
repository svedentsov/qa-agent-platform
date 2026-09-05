const ROLE_LABELS: Record<string, string> = {
  system: 'СИСТЕМНАЯ ИНСТРУКЦИЯ',
  user: 'СООБЩЕНИЕ ПОЛЬЗОВАТЕЛЯ',
  assistant: 'ОТВЕТ АССИСТЕНТА',
  tool: 'РЕЗУЛЬТАТ ИНСТРУМЕНТА',
};

const SECTION_LABELS: Record<string, string> = {
  'Вход': 'Входные данные',
  'Применимость': 'Применимость',
  'Процедура': 'Порядок оценки',
  'Высокий score': 'Высокая оценка',
  'Низкий score': 'Низкая оценка',
  'Reason': 'Требования к объяснению (reason)',
  'Evidence': 'Требования к доказательствам (evidence)',
  'Не учитывать': 'Что не учитывать',
  'Исключения': 'Исключения',
  'Контекст': 'Контекст',
  'Шкала': 'Шкала оценки',
  'Примеры': 'Примеры',
  'JSON': 'Формат ответа',
};

const SECTION_PATTERN = new RegExp(
  `^(${Object.keys(SECTION_LABELS)
    .filter(label => label !== 'JSON')
    .map(label => label.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'))
    .join('|')})\\s*(.*)$`,
);

const markdownEscape = (value: string): string => value
  .replace(/\\/g, '\\\\')
  .replace(/([`*_[\]<>#|])/g, '\\$1');

const tableEscape = (value: string): string => markdownEscape(value)
  .replace(/\r?\n/g, '<br>');

const codeFence = (value: string, language: string): string => {
  const longestFence = Math.max(
    2,
    ...Array.from(value.matchAll(/`+/g), match => match[0].length),
  );
  const fence = '`'.repeat(longestFence + 1);
  return `${fence}${language}\n${value}\n${fence}`;
};

const authoredExampleTable = (value: string): string | null => {
  const normalized = value.replace(/\r\n?/g, '\n').trim();
  const hasExamplesHeading = /^#{1,6}\s+Примеры\s*$/imu.test(normalized);
  const hasExampleTable = [
    /^\|\s*Тип\s*\|\s*Вход\s*\|\s*Ожидаемый score\s*\|\s*Обоснование\s*\|\s*Evidence\s*\|\s*$/imu,
    /^\|\s*Тип\s*\|\s*Вход и контекст\s*\|\s*Score\s*\|\s*Обоснование\s*\|\s*Evidence\s*\|\s*$/imu,
  ].some(pattern => pattern.test(normalized));
  return hasExamplesHeading && hasExampleTable ? normalized : null;
};

const prettyJson = (value: string): string | null => {
  try {
    return JSON.stringify(JSON.parse(value), null, 2);
  } catch {
    return null;
  }
};

const formatUserPromptWithReferenceTables = (value: string): string | null => {
  const marker = '\n\n### СПРАВОЧНЫЕ ДАННЫЕ\n';
  const markerIndex = value.indexOf(marker);
  if (markerIndex < 0) return null;
  const json = prettyJson(value.slice(0, markerIndex).trim());
  if (json === null) return null;
  const referenceTables = value.slice(markerIndex + 2).trim();
  return `${codeFence(json, 'json')}\n\n${referenceTables}`;
};

const splitBullets = (value: string): string[] => value
  .split(/(?:^|\n|\s)•/u)
  .map(item => item.trim())
  .filter(Boolean);

const formatBullets = (value: string): string => {
  const items = splitBullets(value);
  if (items.length === 0) return '';
  if (!value.trimStart().startsWith('•') && items.length === 1) {
    return markdownEscape(items[0]);
  }
  return items.map(item => `- ${markdownEscape(item)}`).join('\n');
};

const splitExampleFields = (record: string): string[] => {
  const fields: string[] = [];
  let current = '';
  let quoted = false;
  let escaped = false;
  for (const character of record) {
    if (escaped) {
      current += character;
      escaped = false;
      continue;
    }
    if (character === '\\' && quoted) {
      current += character;
      escaped = true;
      continue;
    }
    if (character === '"') {
      current += character;
      quoted = !quoted;
      continue;
    }
    if (character === '|' && !quoted) {
      if (current.trim()) fields.push(current.trim());
      current = '';
      continue;
    }
    if (character !== '\n' && character !== '\r') current += character;
  }
  if (current.trim()) fields.push(current.trim());
  return fields;
};

const exampleValue = (value: string): string => {
  const trimmed = value.trim();
  if (trimmed.startsWith('"') && trimmed.endsWith('"')) {
    try {
      return JSON.parse(trimmed) as string;
    } catch {
      return trimmed.slice(1, -1);
    }
  }
  return trimmed;
};

const exampleFieldLabel = (key: string): string => {
  if (key === 't') return 'Заголовок';
  if (key === 'd') return 'Описание';
  if (key === 's') return 'Оценка';
  if (key === 'r') return 'Объяснение';
  if (key === 'e.title') return 'Доказательство из заголовка';
  if (key === 'e.description') return 'Доказательство из описания';
  if (key.startsWith('c.')) return `Контекст — ${key.slice(2)}`;
  return key;
};

const EXAMPLE_LABELS: Record<string, string> = {
  GOOD: 'Хороший пример',
  BAD: 'Пример нарушения',
  BOUNDARY: 'Пограничный пример',
};

const formatExamples = (value: string): string => {
  const starts = Array.from(value.matchAll(/(?:^|\n)(GOOD|BAD|BOUNDARY)\|/g));
  if (starts.length === 0) return codeFence(value.trim(), 'text');
  return starts.map((start, index) => {
    const recordStart = (start.index ?? 0) + (start[0].startsWith('\n') ? 1 : 0);
    const recordEnd = starts[index + 1]?.index ?? value.length;
    const fields = splitExampleFields(value.slice(recordStart, recordEnd));
    const kind = fields.shift() ?? start[1] ?? 'EXAMPLE';
    const rows = fields.map((field) => {
      const separator = field.indexOf('=');
      if (separator < 0) return `- ${markdownEscape(field)}`;
      const key = field.slice(0, separator).trim();
      const fieldValue = exampleValue(field.slice(separator + 1));
      return `- **${markdownEscape(exampleFieldLabel(key))}:** ${markdownEscape(fieldValue)}`;
    });
    return `##### ${EXAMPLE_LABELS[kind] ?? 'Пример'} (${kind})\n\n${rows.join('\n')}`;
  }).join('\n\n');
};

const formatAnchors = (value: string): string => {
  const anchors = value.split(/\r?\n/).map(line => line.trim()).filter(Boolean);
  const rows = anchors.map((anchor) => {
    const match = anchor.match(/^([0-9]+(?:\.[0-9]+)?)=([^:]+):(.*)$/);
    return match ? [match[1], match[2], match[3]] : null;
  });
  if (rows.some(row => row === null)) return formatBullets(value);
  return [
    '| Оценка | Уровень | Интерпретация |',
    '| ---: | --- | --- |',
    ...rows.map(row => `| ${tableEscape(row![0])} | ${tableEscape(row![1])} | ${tableEscape(row![2])} |`),
  ].join('\n');
};

type PromptSection = { label: string; content: string[] };

const structuredSystemPrompt = (value: string): string | null => {
  const lines = value.replace(/\r\n?/g, '\n').split('\n');
  const preface: string[] = [];
  const sections: PromptSection[] = [];
  let current: PromptSection | null = null;

  for (const line of lines) {
    const trimmed = line.trim();
    if (trimmed.startsWith('JSON:')) {
      current = { label: 'JSON', content: [trimmed.slice(5).trim()] };
      sections.push(current);
      continue;
    }
    const match = trimmed.match(SECTION_PATTERN);
    if (match) {
      current = { label: match[1], content: match[2] ? [match[2]] : [] };
      sections.push(current);
    } else if (current) {
      current.content.push(line);
    } else if (trimmed) {
      preface.push(trimmed);
    }
  }
  if (sections.length === 0) return null;

  const formattedPreface = preface.map((line, index) => {
    const identity = line.match(/^([A-Z][A-Z0-9_]+)\s+·\s+(.*)$/);
    if (identity) {
      return `**Проверка:** \`${identity[1]}\`\n\n**Критерий:** ${markdownEscape(identity[2])}`;
    }
    return index === 0 ? `**${markdownEscape(line)}**` : markdownEscape(line);
  });
  const formattedSections = sections.map(({ label, content }) => {
    const rawContent = content.join('\n').trim();
    let formatted = formatBullets(rawContent);
    if (label === 'Шкала') formatted = formatAnchors(rawContent);
    if (label === 'Примеры') formatted = formatExamples(rawContent);
    if (label === 'JSON') formatted = codeFence(rawContent, 'text');
    return `#### ${SECTION_LABELS[label] ?? label}\n\n${formatted}`;
  });
  return [...formattedPreface, ...formattedSections].join('\n\n');
};

const formatRoleContent = (role: string, value: string): string => {
  const normalized = value.trim();
  const json = prettyJson(normalized);
  if (json !== null) return codeFence(json, 'json');
  if (role === 'user') {
    const withReferenceTables = formatUserPromptWithReferenceTables(normalized);
    if (withReferenceTables !== null) return withReferenceTables;
  }
  if (role === 'system') {
    const authored = authoredExampleTable(normalized);
    if (authored !== null) return authored;
    const structured = structuredSystemPrompt(normalized);
    if (structured !== null) return structured;
  }
  return codeFence(normalized, 'text');
};

export const llmPromptMarkdown = (value: unknown): string => {
  if (typeof value !== 'string') {
    return codeFence(JSON.stringify(value ?? null, null, 2) ?? '', 'json');
  }
  const markers = Array.from(
    value.matchAll(/^\[(system|user|assistant|tool)\][ \t]*/gim),
  );
  if (markers.length === 0) return formatRoleContent('system', value);

  return markers.map((marker, index) => {
    const role = marker[1]?.toLowerCase() ?? '';
    const contentStart = (marker.index ?? 0) + marker[0].length;
    const contentEnd = markers[index + 1]?.index ?? value.length;
    const content = value.slice(contentStart, contentEnd);
    return `### ${ROLE_LABELS[role] ?? role.toUpperCase()}\n\n${formatRoleContent(role, content)}`;
  }).join('\n\n---\n\n');
};
