import fs from 'node:fs';
import path from 'node:path';

const root = path.dirname(new URL(import.meta.url).pathname.replace(/^\/(.:)/, '$1'));

function parseCsv(text) {
  const rows = [];
  let row = [];
  let value = '';
  let quoted = false;

  for (let index = 0; index < text.length; index += 1) {
    const character = text[index];
    if (quoted) {
      if (character === '"' && text[index + 1] === '"') {
        value += '"';
        index += 1;
      } else if (character === '"') {
        quoted = false;
      } else {
        value += character;
      }
      continue;
    }
    if (character === '"') {
      quoted = true;
    } else if (character === ',') {
      row.push(value);
      value = '';
    } else if (character === '\n') {
      row.push(value.replace(/\r$/, ''));
      rows.push(row);
      row = [];
      value = '';
    } else {
      value += character;
    }
  }
  if (value.length > 0 || row.length > 0) {
    row.push(value.replace(/\r$/, ''));
    rows.push(row);
  }

  const [headers, ...data] = rows;
  return data.filter((candidate) => candidate.some(Boolean)).map((candidate) =>
    Object.fromEntries(headers.map((header, index) => [header, candidate[index] ?? ''])));
}

function readJsonLines(fileName) {
  return fs.readFileSync(path.join(root, fileName), 'utf8')
    .split(/\r?\n/)
    .map((line, index) => ({ line: index + 1, text: line }))
    .filter(({ text }) => text.trim().length > 0)
    .map(({ line, text }) => ({ line, value: JSON.parse(text) }));
}

function integer(value) {
  return Number.parseInt(value || '0', 10);
}

function decimal(value) {
  return Number.parseFloat(value || '0');
}

function md(value) {
  return String(value ?? '')
    .replaceAll('\\', '\\\\')
    .replaceAll('|', '\\|')
    .replaceAll('\r', ' ')
    .replaceAll('\n', ' ');
}

function classify(row) {
  if (row.mechanism === 'DETERMINISTIC') {
    return {
      priority: '—',
      status: 'DETERMINISTIC_NO_LLM',
      action: 'Проверить алгоритм и итог на калибровочных примерах; LLM request/response неприменимы.',
    };
  }
  if (integer(row.llm_attempts) === 0) {
    return {
      priority: 'P2',
      status: 'LLM_REFERENCE_GATED',
      action: 'Проверить SKIPPED и отдельный E2E с обязательным reference; без reference вызова LLM быть не должно.',
    };
  }
  if (integer(row.failed_results) > 0) {
    return {
      priority: 'P0',
      status: 'LLM_TERMINAL_FAILURE',
      action: 'Исправить prompt/output contract, добавить регрессионный пример и требовать ноль terminal failures.',
    };
  }

  const attempts = integer(row.llm_attempts);
  const retries = integer(row.schema_retries) + integer(row.validator_rejections);
  const retryRate = attempts === 0 ? 0 : retries / attempts;
  if (integer(row.schema_retries) >= 10 || retryRate >= 0.05) {
    return {
      priority: 'P1',
      status: 'LLM_RETRY_HOTSPOT',
      action: 'Устранить двусмысленность prompt/JSON и проверить первый ответ без repair.',
    };
  }
  if (retries > 0 || integer(row.terminal_invalid_outputs) > 0 || integer(row.runtime_failures) > 0 || integer(row.llm_responses_without_cyrillic) > 0 || integer(row.missing_requests) > 0 || integer(row.missing_responses) > 0) {
    return {
      priority: 'P2',
      status: 'LLM_TRACE_ANOMALY',
      action: 'Разобрать конкретный anomaly sample и закрепить targeted regression; менять семантику только при доказанном дефекте.',
    };
  }
  if (row.score_mode === 'CONTINUOUS' && integer(row.distinct_scores) <= 2) {
    return {
      priority: 'P2',
      status: 'LLM_CALIBRATION_REQUIRED',
      action: 'Прогнать positive/boundary/negative minimal pairs; не менять prompt без подтверждения недостатка корпуса или шкалы.',
    };
  }
  return {
    priority: '—',
    status: 'LLM_CLEAN_IN_SCOPE',
    action: 'Сохранить текущую семантику; перепроверить representative request/response в общем E2E.',
  };
}

const matrix = parseCsv(fs.readFileSync(path.join(root, 'evaluator-audit-matrix.csv'), 'utf8'));
const samples = readJsonLines('evaluator-llm-samples.jsonl');
const prompts = readJsonLines('evaluator-production-prompts.jsonl');

const sampleLines = new Map();
for (const sample of samples) {
  const code = sample.value.evaluatorCode;
  const values = sampleLines.get(code) ?? [];
  values.push({
    line: sample.line,
    kind: sample.value.sampleKind ?? 'NO_LLM',
    status: sample.value.attemptStatus ?? '—',
  });
  sampleLines.set(code, values);
}
const promptLines = new Map(prompts.map(({ line, value }) => [value.evaluatorCode, line]));

const statuses = new Map();
for (const row of matrix) {
  const { status } = classify(row);
  statuses.set(status, (statuses.get(status) ?? 0) + 1);
}

const lines = [
  '# Трассировочная матрица 94 production-проверок',
  '',
  'Дата среза: 2026-08-29  ',
  'Профиль: `86d008d6-ce43-4db0-8349-68a433bc96be` v22, 94 bindings  ',
  'Корпус: девять последовательных аудитов, 822 достигнутые строки',
  '',
  '## Как читать evidence',
  '',
  '- Полный production prompt каждой проверки находится в `evaluator-production-prompts.jsonl`; колонка `Prompt line` указывает строку JSONL.',
  '- Фактический request и фактический response находятся в `evaluator-llm-samples.jsonl`; колонка `Trace lines` указывает строки JSONL.',
  '- Для deterministic-проверок в trace присутствует явная запись `NO_LLM` с `requestText=null` и `responseText=null`.',
  '- `SUCCESS` — репрезентативный успешный обмен; `ANOMALY` — retry, validator rejection или terminal failure, который обязателен к ручному разбору.',
  '- Матрица построена из latest terminal evaluator slot каждой достигнутой строки; `partial_failure_count=0` не использовался как замена послотовой сверки.',
  '',
  '## Сводка классификации',
  '',
  '| Класс | Проверок |',
  '|---|---:|',
  ...[...statuses.entries()].sort(([left], [right]) => left.localeCompare(right)).map(([status, count]) => `| \`${status}\` | ${count} |`),
  '',
  '## Полная матрица',
  '',
  '| Код | Русское название | Механизм / шкала | Результаты C/F/S | LLM attempts | Schema / validator | Не-русские ответы | Scores | Класс | Приоритет | Prompt line | Trace lines | Следующее действие |',
  '|---|---|---|---:|---:|---:|---:|---:|---|---:|---:|---|---|',
];

for (const row of matrix) {
  const classification = classify(row);
  const traces = (sampleLines.get(row.evaluator_code) ?? [])
    .map(({ line, kind, status }) => `${line}:${kind}/${status}`)
    .join(', ');
  const scoreSummary = `${row.distinct_scores} distinct; ${row.min_score || '—'}…${row.max_score || '—'}; arbitrary=${row.arbitrary_decimal_scores}`;
  lines.push(
    `| \`${md(row.evaluator_code)}\` | ${md(row.label)} | ${md(row.mechanism)} / ${md(row.score_mode)} | ` +
      `${integer(row.completed_results)}/${integer(row.failed_results)}/${integer(row.skipped_results)} | ` +
      `${integer(row.llm_attempts)} | ${integer(row.schema_retries)}/${integer(row.validator_rejections)} | ` +
      `${integer(row.llm_responses_without_cyrillic)} | ${md(scoreSummary)} | \`${classification.status}\` | ` +
      `${classification.priority} | ${promptLines.get(row.evaluator_code) ?? '—'} | ${md(traces || '—')} | ${md(classification.action)} |`,
  );
}

lines.push(
  '',
  '## Машинно-проверяемые инварианты',
  '',
  `- Ровно 94 строки: **${matrix.length}**.`,
  `- Deterministic: **${matrix.filter((row) => row.mechanism === 'DETERMINISTIC').length}**.`,
  `- LLM: **${matrix.filter((row) => row.mechanism === 'LLM').length}**.`,
  `- LLM с фактическим вызовом в корпусе: **${matrix.filter((row) => row.mechanism === 'LLM' && integer(row.llm_attempts) > 0).length}**.`,
  `- LLM, корректно пропущенные из-за отсутствия reference: **${matrix.filter((row) => row.mechanism === 'LLM' && integer(row.llm_attempts) === 0).length}**.`,
  `- Проверки с terminal failed slots: **${matrix.filter((row) => integer(row.failed_results) > 0).length}**.`,
  '',
  'После исправления матрица должна быть перестроена тем же скриптом; ручное удаление anomaly-строк запрещено.',
  '',
);

const output = path.join(root, '..', '..', '..', 'docs', 'plans', 'push-content-quality-gate', '60a-production-evaluator-trace-matrix.md');
fs.writeFileSync(output, `${lines.join('\n')}\n`, 'utf8');
console.log(`Wrote ${output}`);
