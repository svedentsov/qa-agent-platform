import fs from 'node:fs';
import path from 'node:path';

const root = path.resolve('artifacts/evidence/excel-sequential-audits-20260828');
const currentManifest = JSON.parse(fs.readFileSync(path.join(root, 'push-sber-tabs.manifest.json'), 'utf8'));
const currentUploads = JSON.parse(fs.readFileSync(path.join(root, 'push-sber-tabs.uploads.json'), 'utf8'));
const remainingUploads = JSON.parse(fs.readFileSync(path.join(root, 'remaining-workbooks.uploads.json'), 'utf8'));

const recoveryOverrides = new Map([
  ['Push-Sber-01.07.audit.csv', {
    runId: 'd8a1c87e-1944-4d3c-a9f7-5d8c917c872c',
    originalRunId: '7d718ecb-d30f-4fee-86c5-f7bf15096430',
    supersededRecoveryRunIds: [
      '39d0492a-3326-463d-9a41-a1627290fd53',
      'ab9f9033-b6af-4c1f-8ece-194e37384801',
      '40d8f614-92dc-432a-ac39-d19b71531e5b',
    ],
    cancelledDuplicateRunId: '9648d318-b935-41a2-bfd8-81ec3f016231',
    recoveryReason: 'SERVER_RESTART_LEASE_RETRY_BUDGET_AND_STABLE_JAR_RECOVERY',
  }],
]);

function isoFromDayMonth(value, year = 2026) {
  const match = String(value ?? '').match(/(?:^|[^0-9])(\d{1,2})[._-](\d{1,2})(?:[^0-9]|$)/);
  if (!match) return null;
  const day = Number(match[1]);
  const month = Number(match[2]);
  if (day < 1 || day > 31 || month < 1 || month > 12) return null;
  return `${year}-${String(month).padStart(2, '0')}-${String(day).padStart(2, '0')}`;
}

function isoFromText(value) {
  const full = String(value ?? '').match(/(?:^|[^0-9])(20\d{2})[._-](\d{1,2})[._-](\d{1,2})(?:[^0-9]|$)/);
  if (full) {
    const year = Number(full[1]);
    const month = Number(full[2]);
    const day = Number(full[3]);
    if (month >= 1 && month <= 12 && day >= 1 && day <= 31) {
      return `${year}-${String(month).padStart(2, '0')}-${String(day).padStart(2, '0')}`;
    }
  }
  return isoFromDayMonth(value);
}

const currentBySheet = new Map(currentUploads.uploads.map((upload) => [upload.sheetName, upload]));
const current = currentManifest.sheets
  .filter((sheet) => sheet.selectedForAudit === true)
  .map((sheet, index) => {
    const upload = currentBySheet.get(sheet.sheetName);
    if (!upload) throw new Error(`Missing upload receipt for current sheet ${sheet.sheetName}`);
    const effectiveDate = isoFromDayMonth(sheet.sheetName);
    if (!effectiveDate) throw new Error(`Cannot derive date for current sheet ${sheet.sheetName}`);
    return {
      effectiveDate,
      sourceRank: 0,
      sourceOrder: 0,
      sheetOrder: index,
      sourcePath: currentManifest.sourcePath,
      sourceSha256: currentManifest.sourceSha256,
      sheetName: sheet.sheetName,
      auditName: sheet.auditName,
      expectedRows: sheet.acceptedRows,
      sourceCsvSha256: sheet.csvSha256,
      runId: upload.runId,
      uploadStatus: upload.status,
      preflightStatus: upload.preflightStatus,
    };
  });

const remaining = remainingUploads.uploads.map((upload) => {
  const effectiveDate = upload.effectiveDate
    || isoFromText(upload.auditName)
    || isoFromText(path.basename(upload.sourcePath));
  if (!effectiveDate) throw new Error(`Cannot derive date for remaining audit ${upload.auditName}`);
  return {
    effectiveDate,
    sourceRank: 1,
    sourceOrder: upload.sourceOrder,
    sheetOrder: upload.sheetIndex,
    sourcePath: upload.sourcePath,
    sourceSha256: upload.sourceSha256,
    sheetName: upload.sheetName,
    auditName: upload.auditName,
    expectedRows: upload.expectedRows,
    sourceCsvSha256: upload.sourceCsvSha256,
    runId: upload.runId,
    uploadStatus: upload.status,
    preflightStatus: upload.preflightStatus,
  };
});

const orderedCandidates = [...current, ...remaining]
  .sort((a, b) => a.effectiveDate.localeCompare(b.effectiveDate)
    || a.sourceRank - b.sourceRank
    || a.sourceOrder - b.sourceOrder
    || a.sheetOrder - b.sheetOrder
    || a.auditName.localeCompare(b.auditName, 'ru'));

const firstByCsvSha256 = new Map();
const duplicateAudits = [];
const uniqueCandidates = orderedCandidates.filter((entry) => {
  const first = firstByCsvSha256.get(entry.sourceCsvSha256);
  if (!first) {
    firstByCsvSha256.set(entry.sourceCsvSha256, entry);
    return true;
  }
  duplicateAudits.push({
    ...entry,
    duplicateOfAuditName: first.auditName,
    duplicateOfRunId: first.runId,
    exclusionReason: 'BYTE_IDENTICAL_SOURCE_CSV',
  });
  return false;
});

const queue = uniqueCandidates
  .map((entry, index) => {
    const recovery = recoveryOverrides.get(entry.auditName);
    return {
      ordinal: index + 1,
      ...entry,
      ...(recovery ?? {}),
      executionState: index === 0 ? 'RUNNING_UI' : 'WAITING_FOR_UI_START',
    };
  });

const result = {
  evidenceVersion: 'global-sequential-queue-v1',
  generatedAt: new Date().toISOString(),
  projectId: currentUploads.projectId,
  excludedSheets: ['ОС 15.07'],
  unmappableSheetCount: 4,
  uploadedAuditCount: orderedCandidates.length,
  uploadedRowCount: orderedCandidates.reduce((sum, item) => sum + item.expectedRows, 0),
  duplicateAuditCount: duplicateAudits.length,
  duplicateAudits,
  auditCount: queue.length,
  expectedRowCount: queue.reduce((sum, item) => sum + item.expectedRows, 0),
  defaultProfile: currentUploads.defaultProfile,
  queue,
};

if (result.uploadedAuditCount !== 25) throw new Error(`Expected 25 uploaded audits, got ${result.uploadedAuditCount}`);
if (result.uploadedRowCount !== 2861) throw new Error(`Expected 2861 uploaded rows, got ${result.uploadedRowCount}`);
if (result.auditCount !== 23) throw new Error(`Expected 23 unique audits, got ${result.auditCount}`);
if (result.expectedRowCount !== 2722) throw new Error(`Expected 2722 unique rows, got ${result.expectedRowCount}`);
if (result.duplicateAuditCount !== 2) throw new Error(`Expected 2 duplicate audits, got ${result.duplicateAuditCount}`);
if (new Set(queue.map((item) => item.runId)).size !== queue.length) throw new Error('Run IDs are not unique');
if (new Set(queue.map((item) => item.auditName)).size !== queue.length) throw new Error('Audit names are not unique');
if (queue.some((item) => item.uploadStatus !== 'UPLOADED' || item.preflightStatus !== 'READY')) {
  throw new Error('At least one queued audit is not UPLOADED/READY');
}

fs.writeFileSync(path.join(root, 'global-sequential-queue.json'), `${JSON.stringify(result, null, 2)}\n`, 'utf8');
const markdown = [
  '# Единая последовательная очередь E2E-аудитов',
  '',
  `- Аудитов: \`${result.auditCount}\`.`,
  `- Ожидаемых строк: \`${result.expectedRowCount.toLocaleString('ru-RU')}\`.`,
  `- Загружено draft: \`${result.uploadedAuditCount}\`; побайтовых дубликатов, исключённых из запуска: \`${result.duplicateAuditCount}\`.`,
  '- Все CSV загружены authenticated multipart API со статусами `UPLOADED` и preflight `READY`.',
  '- Запуск разрешён только штатной кнопкой UI, строго по одному после полной терминальной сверки предыдущего.',
  '- Лист `ОС 15.07` исключён по прямому указанию пользователя.',
  ...result.duplicateAudits.map((item) => `- \`${item.auditName}\` не запускается: CSV побайтово совпадает с \`${item.duplicateOfAuditName}\` (SHA-256 \`${item.sourceCsvSha256}\`).`),
  '',
  '| № | Дата | Аудит | Строк | Run ID | Состояние |',
  '|---:|---|---|---:|---|---|',
  ...queue.map((item) => `| ${item.ordinal} | ${item.effectiveDate} | \`${item.auditName}\` | ${item.expectedRows} | \`${item.runId}\` | ${item.executionState} |`),
  '',
  'Авторитетные машиночитаемые данные находятся в `global-sequential-queue.json`.',
  '',
].join('\n');
fs.writeFileSync(path.join(root, 'global-sequential-queue.md'), markdown, 'utf8');
console.log(JSON.stringify({
  auditCount: result.auditCount,
  expectedRowCount: result.expectedRowCount,
  first: queue[0],
  last: queue.at(-1),
}, null, 2));
