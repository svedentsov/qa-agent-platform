import fs from "node:fs/promises";
import path from "node:path";
import crypto from "node:crypto";
import { pathToFileURL } from "node:url";

const artifactToolUrl = pathToFileURL(
  "C:/Users/Igor/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/@oai/artifact-tool/dist/artifact_tool.mjs",
).href;
const { FileBlob, SpreadsheetFile } = await import(artifactToolUrl);

const workbookPaths = [
  "C:/Users/Igor/Downloads/Push_Сбер_0809_all.xlsx",
  "C:/Users/Igor/Downloads/2026.08.17 results_17_08.xlsx",
  "C:/Users/Igor/Downloads/2026.08.18 results_with_deeplink.xlsx",
  "C:/Users/Igor/Downloads/2026.08.19 results_100_new.xlsx",
  "C:/Users/Igor/Downloads/2026.08.20 results_qwen_3_8.xlsx",
  "C:/Users/Igor/Downloads/2026.07.22 Самокат - замечания.xlsx",
  "C:/Users/Igor/Downloads/2026.08.21 results_qwen_3_8_new.xlsx",
  "C:/Users/Igor/Downloads/2026.07.31 merge_push.xlsx",
  "C:/Users/Igor/Downloads/2026.08.07 Самокат.xlsx",
  "C:/Users/Igor/Downloads/results_21_08 (1).xlsx",
  "C:/Users/Igor/Downloads/2026.08.24 Push Сбер 15-31.07.xlsx",
  "C:/Users/Igor/Downloads/2026.08.25 results_reasoning_on.xlsx",
  "C:/Users/Igor/Downloads/2026.08.26 results_26_08.xlsx",
  "C:/Users/Igor/Downloads/Push Сбер 15-31.07.xlsx",
  "C:/Users/Igor/Downloads/push_Самокат_0825 (3).xlsx",
  "C:/Users/Igor/Downloads/Самокат 07.08.xlsx",
  "C:/Users/Igor/Downloads/Самокат_22.07 (3).xlsx",
];

const searchRoots = ["C:/Users/Igor/Downloads", "C:/Users/Igor/Downloads/push", "C:/Users/Igor/Downloads/пушы"];

async function resolveWorkbook(candidate) {
  try {
    await fs.access(candidate);
    return candidate;
  } catch {
    const base = path.basename(candidate).toLocaleLowerCase("ru-RU");
    for (const root of searchRoots) {
      let entries;
      try {
        entries = await fs.readdir(root, { withFileTypes: true });
      } catch {
        continue;
      }
      const match = entries.find((entry) => entry.isFile() && entry.name.toLocaleLowerCase("ru-RU") === base);
      if (match) return path.join(root, match.name);
    }
    return null;
  }
}

function valueShape(values) {
  if (!Array.isArray(values)) return { rows: 0, cols: 0 };
  let lastRow = -1;
  let lastColumn = -1;
  for (let rowIndex = 0; rowIndex < values.length; rowIndex += 1) {
    const row = Array.isArray(values[rowIndex]) ? values[rowIndex] : [];
    for (let columnIndex = row.length - 1; columnIndex >= 0; columnIndex -= 1) {
      const value = row[columnIndex];
      if (value !== null && value !== undefined && value !== "") {
        lastRow = Math.max(lastRow, rowIndex);
        lastColumn = Math.max(lastColumn, columnIndex);
        break;
      }
    }
  }
  return { rows: lastRow + 1, cols: lastColumn + 1 };
}

const seen = new Set();
const inventory = [];

for (const candidate of workbookPaths) {
  const resolved = await resolveWorkbook(candidate);
  if (!resolved) {
    inventory.push({ requestedPath: candidate, status: "missing" });
    continue;
  }
  const canonical = path.resolve(resolved).toLocaleLowerCase("ru-RU");
  if (seen.has(canonical)) continue;
  seen.add(canonical);

  const bytes = await fs.readFile(resolved);
  const sha256 = crypto.createHash("sha256").update(bytes).digest("hex");
  const blob = await FileBlob.load(resolved);
  const workbook = await SpreadsheetFile.importXlsx(blob);
  const worksheets = workbook.worksheets.items;
  const sheets = [];

  for (let index = 0; index < worksheets.length; index += 1) {
    const sheet = worksheets[index];
    const usedRange = sheet.getUsedRange(true);
    const values = usedRange ? usedRange.values : [];
    const shape = valueShape(values);
    sheets.push({
      index,
      name: sheet.name,
      usedRangeAddress: usedRange?.address ?? null,
      rowCount: shape.rows,
      columnCount: shape.cols,
      firstRows: values.slice(0, 4).map((row) => row.slice(0, 20)),
    });
  }

  inventory.push({
    requestedPath: candidate,
    resolvedPath: resolved,
    status: "available",
    byteLength: bytes.length,
    sha256,
    sheets,
  });
}

const outputPath = path.resolve(
  "C:/Users/Igor/IdeaProjects/qa-agent-platform/artifacts/evidence/excel-sequential-audits-20260828/all-workbook-inventory.raw.json",
);
await fs.writeFile(outputPath, `${JSON.stringify(inventory, null, 2)}\n`, "utf8");
console.log(JSON.stringify({ outputPath, workbookCount: inventory.filter((item) => item.status === "available").length, missing: inventory.filter((item) => item.status === "missing").map((item) => item.requestedPath) }, null, 2));
