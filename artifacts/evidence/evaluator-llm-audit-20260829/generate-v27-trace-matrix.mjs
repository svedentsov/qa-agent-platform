import fs from 'node:fs';
import path from 'node:path';

const evidenceRoot = path.dirname(new URL(import.meta.url).pathname.replace(/^\/(.:)/, '$1'));
const tracePath = path.join(evidenceRoot, 'e2e-v27', 'evaluator-traces.jsonl');
const records = fs.readFileSync(tracePath, 'utf8')
  .split(/\r?\n/)
  .filter((line) => line.trim().length > 0)
  .map((line, index) => ({ line: index + 1, value: JSON.parse(line) }));

if (records.length !== 94) {
  throw new Error(`Expected 94 v27 evaluator traces, got ${records.length}.`);
}

function escapeMarkdown(value) {
  return String(value ?? '—')
    .replaceAll('\\', '\\\\')
    .replaceAll('|', '\\|')
    .replaceAll('\r', ' ')
    .replaceAll('\n', ' ');
}

function classification(trace) {
  if (trace.mechanism === 'DETERMINISTIC') {
    return 'DETERMINISTIC_NO_LLM';
  }
  if (trace.resultStats.failed > 0) {
    return 'LLM_TERMINAL_FAILURE';
  }
  if (trace.noCallReason === 'NOT_APPLICABLE_REFERENCE_GATED') {
    return 'LLM_REFERENCE_GATED';
  }
  if (trace.attemptStats.schemaRetries > 0 || trace.attemptStats.validatorRejections > 0) {
    return 'LLM_RECOVERED_RETRY';
  }
  return 'LLM_CLEAN_IN_SCOPE';
}

const classCounts = new Map();
for (const { value } of records) {
  const key = classification(value);
  classCounts.set(key, (classCounts.get(key) ?? 0) + 1);
}

const totals = records.reduce((summary, { value }) => {
  summary.results += Number(value.resultStats.total ?? 0);
  summary.completed += Number(value.resultStats.completed ?? 0);
  summary.skipped += Number(value.resultStats.skipped ?? 0);
  summary.failed += Number(value.resultStats.failed ?? 0);
  summary.numeric += Number(value.resultStats.numeric ?? 0);
  summary.attempts += Number(value.attemptStats.total ?? 0);
  summary.completedAttempts += Number(value.attemptStats.completed ?? 0);
  summary.schemaRetries += Number(value.attemptStats.schemaRetries ?? 0);
  return summary;
}, {
  results: 0,
  completed: 0,
  skipped: 0,
  failed: 0,
  numeric: 0,
  attempts: 0,
  completedAttempts: 0,
  schemaRetries: 0,
});

const lines = [
  '# Трассировочная матрица current profile v27',
  '',
  'Дата среза: 2026-08-29  ',
  'Профиль: `4faf3536-3247-4198-9f7f-ebb380a8d2ba` v27, 94 bindings  ',
  'Targeted run: `b627b777-15b8-43f7-9b9c-b3247eaf141b`, 8 строк',
  '',
  '## Граница доказательства',
  '',
  '- Полный compiled prompt и фактические request/response находятся в `artifacts/evidence/evaluator-llm-audit-20260829/e2e-v27/evaluator-traces.jsonl`; колонка `Trace line` указывает номер JSONL-записи.',
  '- Targeted CSV содержит push title/description, но не insight-поля. Поэтому 11 insight-only LLM owners корректно `SKIPPED` и требуют отдельного current-v27 reference corpus.',
  '- `LLM_RECOVERED_RETRY` означает, что итоговый слот сохранён, но первый provider response был отклонён; anomaly sample также находится в JSONL.',
  '- Эта матрица доказывает runtime/output contract v27, но не заменяет semantic calibration на всех исторических строках.',
  '',
  '## Сводка',
  '',
  '| Класс | Проверок |',
  '|---|---:|',
  ...[...classCounts.entries()].sort(([left], [right]) => left.localeCompare(right))
    .map(([key, count]) => `| \`${key}\` | ${count} |`),
  '',
  `- Terminal results: **${totals.results}** = ${totals.completed} completed + ${totals.skipped} skipped + ${totals.failed} failed.`,
  `- Numeric results: **${totals.numeric}**.`,
  `- Provider attempts: **${totals.attempts}** = ${totals.completedAttempts} completed + ${totals.schemaRetries} recovered schema retry.`,
  '',
  '## Полная матрица 94 owners',
  '',
  '| Код | Русское название | Механизм / шкала | Версия | C/S/F | Numeric | Attempts / retries | Класс | Trace line |',
  '|---|---|---|---:|---:|---:|---:|---|---:|',
];

for (const { line, value } of records) {
  lines.push(
    `| \`${escapeMarkdown(value.evaluatorCode)}\` | ${escapeMarkdown(value.label)} | ` +
      `${escapeMarkdown(value.mechanism)} / ${escapeMarkdown(value.scoreMode)} | ` +
      `${Number(value.versionNumber)} | ` +
      `${Number(value.resultStats.completed)}/${Number(value.resultStats.skipped)}/${Number(value.resultStats.failed)} | ` +
      `${Number(value.resultStats.numeric)} | ` +
      `${Number(value.attemptStats.total)}/${Number(value.attemptStats.schemaRetries) + Number(value.attemptStats.validatorRejections)} | ` +
      `\`${classification(value)}\` | ${line} |`,
  );
}

lines.push(
  '',
  '## Непокрытая часть current-v27',
  '',
  'Для полного фактического request/response покрытия всех 55 LLM owners нужен отдельный v27-корпус с заполненными `insight_title` и `insight_description`. До него 11 `LLM_REFERENCE_GATED` считаются корректно пропущенными, но не семантически откалиброванными на v27.',
  '',
);

const outputPath = path.join(
  evidenceRoot,
  '..',
  '..',
  '..',
  'docs',
  'plans',
  'push-content-quality-gate',
  '60l-production-evaluator-trace-matrix-v27.md',
);
fs.writeFileSync(outputPath, `${lines.join('\n')}\n`, 'utf8');
console.log(`Wrote ${outputPath}`);
