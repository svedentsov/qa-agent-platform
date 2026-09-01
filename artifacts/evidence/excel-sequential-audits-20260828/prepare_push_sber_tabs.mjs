import fs from "node:fs/promises";
import path from "node:path";
import crypto from "node:crypto";
import { pathToFileURL } from "node:url";

const sourcePath = "C:/Users/Igor/Downloads/push/Push Сбер 15-31.07.xlsx";
const outputDir = "C:/Users/Igor/IdeaProjects/qa-agent-platform/artifacts/evidence/excel-sequential-audits-20260828/csv";
const manifestPath = "C:/Users/Igor/IdeaProjects/qa-agent-platform/artifacts/evidence/excel-sequential-audits-20260828/push-sber-tabs.manifest.json";
const artifactToolUrl = pathToFileURL(
  "C:/Users/Igor/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/@oai/artifact-tool/dist/artifact_tool.mjs",
).href;
const { FileBlob, SpreadsheetFile } = await import(artifactToolUrl);

const canonicalColumns = [
  "id",
  "insight_title",
  "insight_description",
  "push_title",
  "push_text",
];

const aliases = {
  id: ["id", "user_id"],
  insight_title: ["insight_title"],
  insight_description: ["insight_description"],
  push_title: ["push_title", "пуш (заголовок)"],
  push_text: ["push_text", "пуш (текст)"],
};

const auditNames = {
  "01.07": "Push-Sber-01.07.audit.csv",
  "15.07": "Push-Sber-15.07.audit.csv",
  "ОС 15.07": "Push-Sber-OS-15.07.audit.csv",
  "16.07": "Push-Sber-16.07.audit.csv",
  "20.07": "Push-Sber-20.07.audit.csv",
  "21.07": "Push-Sber-21.07.audit.csv",
  "22.07": "Push-Sber-22.07.audit.csv",
  "06.08": "Push-Sber-06.08.audit.csv",
  "21.08": "Push-Sber-21.08.audit.csv",
  "24.08": "Push-Sber-24.08.audit.csv",
  "26.08": "Push-Sber-26.08.audit.csv",
};
const skippedSheets = new Set(["ОС 15.07"]);

function sha256(bytes) {
  return crypto.createHash("sha256").update(bytes).digest("hex");
}

function normalizeHeader(value) {
  return String(value ?? "")
    .normalize("NFKC")
    .replace(/\u00a0/g, " ")
    .trim()
    .toLocaleLowerCase("ru-RU");
}

function cellText(value) {
  if (value === null || value === undefined) return "";
  if (typeof value === "string") return value.normalize("NFC");
  if (typeof value === "number" && Number.isFinite(value)) return String(value);
  return String(value).normalize("NFC");
}

function csvCell(value) {
  const text = cellText(value);
  return /[",\r\n]/.test(text) ? `"${text.replaceAll('"', '""')}"` : text;
}

function csvDocument(rows) {
  return `\uFEFF${rows.map((row) => row.map(csvCell).join(",")).join("\r\n")}\r\n`;
}

function dateKey(sheetName, index) {
  const match = sheetName.match(/(?<!\d)(\d{2})\.(\d{2})(?!\d)/);
  if (!match) return { hasDate: false, value: Number.MAX_SAFE_INTEGER, index };
  const day = Number(match[1]);
  const month = Number(match[2]);
  return { hasDate: true, value: month * 100 + day, index };
}

function headerMapping(values, sheetName) {
  for (let rowIndex = 0; rowIndex < Math.min(values.length, 12); rowIndex += 1) {
    const normalized = values[rowIndex].map(normalizeHeader);
    const mapping = {};
    for (const column of canonicalColumns) {
      const accepted = aliases[column];
      const columnIndex = normalized.findIndex((header) => accepted.includes(header));
      mapping[column] = columnIndex >= 0 ? columnIndex : null;
    }
    if (mapping.push_title !== null && mapping.push_text !== null) {
      return { rowIndex, mapping };
    }
  }
  throw new Error(`Could not find push_title/push_text headers on sheet ${sheetName}`);
}

await fs.mkdir(outputDir, { recursive: true });
const sourceBytes = await fs.readFile(sourcePath);
const workbook = await SpreadsheetFile.importXlsx(await FileBlob.load(sourcePath));
const prepared = [];

for (let sheetIndex = 0; sheetIndex < workbook.worksheets.items.length; sheetIndex += 1) {
  const sheet = workbook.worksheets.items[sheetIndex];
  const usedRange = sheet.getUsedRange(true);
  const values = usedRange?.values ?? [];
  const { rowIndex: headerRowIndex, mapping } = headerMapping(values, sheet.name);
  const rows = [];
  const exclusions = [];
  const duplicateKeys = new Map();

  for (let index = headerRowIndex + 1; index < values.length; index += 1) {
    const sourceRow = values[index];
    const row = Object.fromEntries(canonicalColumns.map((column) => {
      const sourceColumn = mapping[column];
      return [column, sourceColumn === null ? "" : cellText(sourceRow[sourceColumn])];
    }));

    const hasTitle = row.push_title.trim().length > 0;
    const hasText = row.push_text.trim().length > 0;
    if (!hasTitle && !hasText) {
      exclusions.push({ excelRow: index + 1, reason: "EMPTY_PUSH_PAIR" });
      continue;
    }
    if (!hasTitle || !hasText) {
      exclusions.push({
        excelRow: index + 1,
        reason: hasTitle ? "MISSING_PUSH_TEXT" : "MISSING_PUSH_TITLE",
        pushTitle: row.push_title,
        pushText: row.push_text,
      });
      continue;
    }
    const hasInsightTitle = row.insight_title.trim().length > 0;
    const hasInsightDescription = row.insight_description.trim().length > 0;
    if (hasInsightTitle !== hasInsightDescription) {
      exclusions.push({
        excelRow: index + 1,
        reason: "INCOMPLETE_INSIGHT_PAIR",
        insightTitle: row.insight_title,
        insightDescription: row.insight_description,
      });
      continue;
    }

    const duplicateKey = JSON.stringify(canonicalColumns.map((column) => row[column]));
    if (duplicateKeys.has(duplicateKey)) {
      exclusions.push({
        excelRow: index + 1,
        reason: "EXACT_DUPLICATE_CANDIDATE",
        firstExcelRow: duplicateKeys.get(duplicateKey),
      });
      continue;
    }
    duplicateKeys.set(duplicateKey, index + 1);
    rows.push({ excelRow: index + 1, ...row });
  }

  const auditName = auditNames[sheet.name];
  if (!auditName) throw new Error(`Audit filename is not configured for sheet ${sheet.name}`);
  const selectedForAudit = !skippedSheets.has(sheet.name);
  const csvPath = selectedForAudit ? path.join(outputDir, auditName) : null;
  const csvRows = [canonicalColumns, ...rows.map((row) => canonicalColumns.map((column) => row[column]))];
  const csv = csvDocument(csvRows);
  const csvBytes = Buffer.from(csv, "utf8");
  if (selectedForAudit) await fs.writeFile(csvPath, csvBytes);

  prepared.push({
    sheetIndex,
    sheetName: sheet.name,
    chronologicalKey: dateKey(sheet.name, sheetIndex),
    usedRangeAddress: usedRange?.address ?? null,
    headerExcelRow: headerRowIndex + 1,
    sourceDataRows: Math.max(0, values.length - headerRowIndex - 1),
    acceptedRows: rows.length,
    exclusions,
    mapping,
    selectedForAudit,
    auditName,
    csvPath,
    csvByteLength: selectedForAudit ? csvBytes.length : null,
    csvSha256: selectedForAudit ? sha256(csvBytes) : null,
    acceptedSourceRows: rows.map((row) => row.excelRow),
  });
}

prepared.sort((left, right) => (
  left.chronologicalKey.value - right.chronologicalKey.value
  || left.sheetIndex - right.sheetIndex
));

const manifest = {
  generatedAt: new Date().toISOString(),
  sourcePath,
  sourceByteLength: sourceBytes.length,
  sourceSha256: sha256(sourceBytes),
  canonicalColumns,
  sheetCount: prepared.length,
  selectedSheetCount: prepared.filter((sheet) => sheet.selectedForAudit).length,
  skippedSheetNames: prepared.filter((sheet) => !sheet.selectedForAudit).map((sheet) => sheet.sheetName),
  sheets: prepared,
};
await fs.writeFile(manifestPath, `${JSON.stringify(manifest, null, 2)}\n`, "utf8");
console.log(JSON.stringify({
  manifestPath,
  sourceSha256: manifest.sourceSha256,
  sheets: prepared.map(({ sheetName, selectedForAudit, auditName, acceptedRows, exclusions, csvSha256 }) => ({
    sheetName,
    selectedForAudit,
    auditName,
    acceptedRows,
    excludedRows: exclusions.length,
    csvSha256,
  })),
}, null, 2));
