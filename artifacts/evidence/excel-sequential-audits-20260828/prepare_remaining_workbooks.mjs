import fs from "node:fs/promises";
import path from "node:path";
import crypto from "node:crypto";
import { pathToFileURL } from "node:url";

const evidenceRoot = "C:/Users/Igor/IdeaProjects/qa-agent-platform/artifacts/evidence/excel-sequential-audits-20260828";
const outputDir = `${evidenceRoot}/remaining-csv`;
const manifestPath = `${evidenceRoot}/remaining-workbooks.manifest.json`;
const artifactToolUrl = pathToFileURL(
  "C:/Users/Igor/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/@oai/artifact-tool/dist/artifact_tool.mjs",
).href;
const { FileBlob, SpreadsheetFile } = await import(artifactToolUrl);

const sources = [
  { order: 1, path: "C:/Users/Igor/Downloads/push/Push_Сбер_0809_all.xlsx", prefix: "Push-Sber-0809-all" },
  { order: 2, path: "C:/Users/Igor/Downloads/push/2026.08.17 results_17_08.xlsx", prefix: "Results-2026.08.17" },
  { order: 3, path: "C:/Users/Igor/Downloads/push/2026.08.18 results_with_deeplink.xlsx", prefix: "Results-2026.08.18-deeplink" },
  { order: 4, path: "C:/Users/Igor/Downloads/push/2026.08.19 results_100_new.xlsx", prefix: "Results-2026.08.19-100-new" },
  { order: 5, path: "C:/Users/Igor/Downloads/push/2026.08.20 results_qwen_3_8.xlsx", prefix: "Results-2026.08.20-qwen-3-8" },
  { order: 6, path: "C:/Users/Igor/Downloads/push/2026.07.22 Самокат - замечания.xlsx", prefix: "Samokat-2026.07.22-remarks" },
  { order: 7, path: "C:/Users/Igor/Downloads/push/2026.08.21 results_qwen_3_8_new.xlsx", prefix: "Results-2026.08.21-qwen-3-8-new" },
  { order: 8, path: "C:/Users/Igor/Downloads/push/2026.07.31 merge_push.xlsx", prefix: "Merged-push-2026.07.31" },
  { order: 9, path: "C:/Users/Igor/Downloads/push/2026.08.07 Самокат.xlsx", prefix: "Samokat-2026.08.07" },
  { order: 10, path: "C:/Users/Igor/Downloads/push/2026.08.24 Push Сбер 15-31.07.xlsx", prefix: "Push-Sber-2026.08.24" },
  { order: 11, path: "C:/Users/Igor/Downloads/push/2026.08.25 results_reasoning_on.xlsx", prefix: "Results-2026.08.25-reasoning-on" },
  { order: 12, path: "C:/Users/Igor/Downloads/push/2026.08.26 results_26_08.xlsx", prefix: "Results-2026.08.26" },
  { order: 13, path: "C:/Users/Igor/Downloads/push_Самокат_0825 (3).xlsx", prefix: "Samokat-2026.08.25-feedback" },
  { order: 14, path: "C:/Users/Igor/Downloads/Самокат 07.08.xlsx", prefix: "Samokat-07.08-copy" },
  { order: 15, path: "C:/Users/Igor/Downloads/Самокат_22.07 (3).xlsx", prefix: "Samokat-22.07-copy" },
];

const columns = ["id", "insight_title", "insight_description", "push_title", "push_text"];
const aliases = {
  id: ["id", "user_id"],
  insight_title: ["insight_title"],
  insight_description: ["insight_description"],
  push_title: ["push_title", "пуш (заголовок)"],
  push_text: ["push_text", "пуш (текст)"],
};

function sha256(bytes) {
  return crypto.createHash("sha256").update(bytes).digest("hex");
}

function text(value) {
  if (value === null || value === undefined) return "";
  return String(value).normalize("NFC");
}

function normalizedHeader(value) {
  return text(value).normalize("NFKC").replace(/\u00a0/g, " ").trim().toLocaleLowerCase("ru-RU");
}

function headerMapping(values) {
  for (let rowIndex = 0; rowIndex < Math.min(values.length, 12); rowIndex += 1) {
    const headers = values[rowIndex].map(normalizedHeader);
    const mapping = Object.fromEntries(columns.map((column) => {
      const index = headers.findIndex((header) => aliases[column].includes(header));
      return [column, index >= 0 ? index : null];
    }));
    if (mapping.push_title !== null && mapping.push_text !== null) return { rowIndex, mapping };
  }
  return null;
}

const transliteration = new Map(Object.entries({
  а:"a",б:"b",в:"v",г:"g",д:"d",е:"e",ё:"e",ж:"zh",з:"z",и:"i",й:"y",к:"k",л:"l",м:"m",н:"n",о:"o",п:"p",р:"r",с:"s",т:"t",у:"u",ф:"f",х:"h",ц:"ts",ч:"ch",ш:"sh",щ:"sch",ъ:"",ы:"y",ь:"",э:"e",ю:"yu",я:"ya",
}));

function slug(value) {
  const chars = [];
  for (const character of text(value).toLocaleLowerCase("ru-RU")) {
    chars.push(transliteration.has(character) ? transliteration.get(character) : character);
  }
  return chars.join("")
    .replace(/[^a-z0-9.]+/g, "-")
    .replace(/^-+|-+$/g, "")
    .replace(/-+/g, "-") || "sheet";
}

function csvCell(value) {
  const valueText = text(value);
  return /[",\r\n]/.test(valueText) ? `"${valueText.replaceAll('"', '""')}"` : valueText;
}

function csvDocument(rows) {
  return Buffer.from(`\uFEFF${rows.map((row) => row.map(csvCell).join(",")).join("\r\n")}\r\n`, "utf8");
}

function parsedDate(name) {
  let match = text(name).match(/(?<!\d)(20\d{2})[._-](\d{2})[._-](\d{2})(?!\d)/);
  if (match) return `${match[1]}-${match[2]}-${match[3]}`;
  match = text(name).match(/(?<!\d)(\d{2})\.(\d{2})(?!\d)/);
  if (match) return `2026-${match[2]}-${match[1]}`;
  return null;
}

await fs.mkdir(outputDir, { recursive: true });
const entries = [];

for (const source of sources) {
  const sourceBytes = await fs.readFile(source.path);
  const sourceHash = sha256(sourceBytes);
  const workbook = await SpreadsheetFile.importXlsx(await FileBlob.load(source.path));
  for (let sheetIndex = 0; sheetIndex < workbook.worksheets.items.length; sheetIndex += 1) {
    const sheet = workbook.worksheets.items[sheetIndex];
    const values = sheet.getUsedRange(true)?.values ?? [];
    const detected = headerMapping(values);
    const base = {
      sourceOrder: source.order,
      sourcePath: source.path,
      sourceSha256: sourceHash,
      sheetIndex,
      sheetName: sheet.name,
      effectiveDate: parsedDate(sheet.name) ?? parsedDate(path.basename(source.path)),
    };

    if (!detected) {
      entries.push({
        ...base,
        status: "UNMAPPABLE_MISSING_PUSH_PAIR",
        headerPreview: (values[0] ?? []).slice(0, 12).map(text),
      });
      continue;
    }

    const { rowIndex: headerRowIndex, mapping } = detected;
    const accepted = [];
    const exclusions = [];
    const duplicateMap = new Map();
    for (let index = headerRowIndex + 1; index < values.length; index += 1) {
      const sourceRow = values[index];
      const row = Object.fromEntries(columns.map((column) => [
        column,
        mapping[column] === null ? "" : text(sourceRow[mapping[column]]),
      ]));
      const title = row.push_title.trim();
      const body = row.push_text.trim();
      if (!title && !body) {
        exclusions.push({ excelRow: index + 1, reason: "EMPTY_PUSH_PAIR" });
        continue;
      }
      if (!title || !body) {
        exclusions.push({ excelRow: index + 1, reason: title ? "MISSING_PUSH_TEXT" : "MISSING_PUSH_TITLE" });
        continue;
      }
      const insightTitle = row.insight_title.trim();
      const insightDescription = row.insight_description.trim();
      if (Boolean(insightTitle) !== Boolean(insightDescription)) {
        exclusions.push({ excelRow: index + 1, reason: "INCOMPLETE_INSIGHT_PAIR" });
        continue;
      }
      if (mapping.id === null) {
        row.id = `source-row:${sourceHash.slice(0, 12)}:${sheetIndex + 1}:${index + 1}`;
      }
      const duplicateKey = JSON.stringify(columns.map((column) => row[column]));
      const firstExcelRow = duplicateMap.get(duplicateKey);
      if (firstExcelRow) {
        exclusions.push({ excelRow: index + 1, reason: "EXACT_DUPLICATE_CANDIDATE", firstExcelRow });
        continue;
      }
      duplicateMap.set(duplicateKey, index + 1);
      accepted.push({ excelRow: index + 1, ...row });
    }

    const duplicateCount = exclusions.filter((item) => item.reason === "EXACT_DUPLICATE_CANDIDATE").length;
    const auditName = `${source.prefix}-${slug(sheet.name)}.audit.csv`;
    const csvPath = path.join(outputDir, auditName);
    const csvBytes = csvDocument([columns, ...accepted.map((row) => columns.map((column) => row[column]))]);
    await fs.writeFile(csvPath, csvBytes);
    entries.push({
      ...base,
      status: accepted.length > 0 ? "PREPARED" : "NO_VALID_PUSH_ROWS",
      headerExcelRow: headerRowIndex + 1,
      mapping,
      syntheticSourceRowId: mapping.id === null,
      sourceDataRows: Math.max(0, values.length - headerRowIndex - 1),
      acceptedRows: accepted.length,
      acceptedSourceRows: accepted.map((row) => row.excelRow),
      exclusions,
      duplicateCount,
      auditName,
      csvPath,
      csvByteLength: csvBytes.length,
      csvSha256: sha256(csvBytes),
    });
  }
}

entries.sort((left, right) => {
  if (left.effectiveDate && right.effectiveDate && left.effectiveDate !== right.effectiveDate) {
    return left.effectiveDate.localeCompare(right.effectiveDate);
  }
  if (left.effectiveDate && !right.effectiveDate) return -1;
  if (!left.effectiveDate && right.effectiveDate) return 1;
  return left.sourceOrder - right.sourceOrder || left.sheetIndex - right.sheetIndex;
});

const manifest = {
  generatedAt: new Date().toISOString(),
  sourceCount: sources.length,
  sheetCount: entries.length,
  preparedSheetCount: entries.filter((entry) => entry.status === "PREPARED").length,
  unmappableSheetCount: entries.filter((entry) => entry.status === "UNMAPPABLE_MISSING_PUSH_PAIR").length,
  preparedRowCount: entries.reduce((sum, entry) => sum + (entry.acceptedRows ?? 0), 0),
  entries,
};
await fs.writeFile(manifestPath, `${JSON.stringify(manifest, null, 2)}\n`, "utf8");
console.log(JSON.stringify({
  manifestPath,
  sourceCount: manifest.sourceCount,
  sheetCount: manifest.sheetCount,
  preparedSheetCount: manifest.preparedSheetCount,
  unmappableSheetCount: manifest.unmappableSheetCount,
  preparedRowCount: manifest.preparedRowCount,
  duplicateRows: entries.reduce((sum, entry) => sum + (entry.duplicateCount ?? 0), 0),
  statuses: Object.fromEntries([...new Set(entries.map((entry) => entry.status))].map((status) => [status, entries.filter((entry) => entry.status === status).length])),
}, null, 2));
