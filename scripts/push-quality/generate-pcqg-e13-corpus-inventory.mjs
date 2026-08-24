import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";

const root = path.resolve(import.meta.dirname, "../..");
const outputPath = path.join(
  root,
  "docs/plans/push-content-quality-gate/51k-situational-corpus-inventory.json",
);
const expectedSourceDigest = "1959e45255f6061c0d49ffe591a9c1813a74fbc8a19d023c280417c05fad575d";
const sourceArgument = process.argv.find((value) => value.startsWith("--source="));

function sha256(value) {
  return crypto.createHash("sha256").update(value).digest("hex");
}

function normalizedMarkdown(value) {
  return value
    .replaceAll("**", "")
    .replace(/\\([!\-])/g, "$1")
    .trim();
}

function parseSnapshot(sourcePath) {
  const bytes = fs.readFileSync(sourcePath);
  const digest = sha256(bytes);
  if (digest !== expectedSourceDigest) {
    throw new Error(`Unexpected corpus snapshot digest ${digest}`);
  }
  const lines = bytes.toString("utf8").split(/\r?\n/);
  const records = [];
  for (let index = 0; index < lines.length; index += 1) {
    const raw = lines[index].trim();
    const bold = raw.match(/^\*\*(.+?)\*\*$/u);
    const emojiOnly = /^(?:\p{Extended_Pictographic}\uFE0F?){2,}$/u.test(raw);
    if (!bold && !emojiOnly) continue;
    const title = normalizedMarkdown(bold?.[1] ?? raw);
    let descriptionIndex = index + 1;
    while (descriptionIndex < lines.length && !lines[descriptionIndex].trim()) {
      descriptionIndex += 1;
    }
    if (descriptionIndex >= lines.length) {
      throw new Error(`Corpus title without description at line ${index + 1}`);
    }
    const description = normalizedMarkdown(lines[descriptionIndex]);
    if (!description || /^\*\*/u.test(description)) {
      throw new Error(`Corpus description is invalid at line ${descriptionIndex + 1}`);
    }
    const ordinal = records.length + 1;
    records.push({
      sourceItemId: `CORPUS-${String(ordinal).padStart(4, "0")}`,
      sourceLine: index + 1,
      contentDigest: sha256(JSON.stringify({ title, description })),
      titleCodePoints: [...title].length,
      descriptionCodePoints: [...description].length,
      reviewDisposition: "CALIBRATION_CANDIDATE_NOT_NORMATIVE",
    });
  }
  if (records.length !== 74) {
    throw new Error(`Expected 74 corpus pairs, got ${records.length}`);
  }
  return {
    contractVersion: "pcqg-e13-situational-corpus-inventory-v1",
    sourceDigest: digest,
    sourceItemCount: records.length,
    textRetentionPolicy: "Only item hashes and structural metadata are retained; source text stays in the controlled document.",
    sourceItems: records,
  };
}

if (sourceArgument) {
  const inventory = parseSnapshot(sourceArgument.slice("--source=".length));
  fs.writeFileSync(outputPath, `${JSON.stringify(inventory, null, 2)}\n`, "utf8");
  console.log(`Captured ${inventory.sourceItemCount} corpus pairs without source text.`);
} else {
  if (!fs.existsSync(outputPath)) {
    throw new Error("Corpus inventory is missing; provide --source=<snapshot.md>");
  }
  const inventory = JSON.parse(fs.readFileSync(outputPath, "utf8"));
  if (inventory.contractVersion !== "pcqg-e13-situational-corpus-inventory-v1"
    || inventory.sourceDigest !== expectedSourceDigest
    || inventory.sourceItemCount !== 74
    || inventory.sourceItems.length !== 74
    || new Set(inventory.sourceItems.map((item) => item.sourceItemId)).size !== 74
    || new Set(inventory.sourceItems.map((item) => item.contentDigest)).size !== 74) {
    throw new Error("Corpus inventory contract is invalid");
  }
  console.log("Verified 74 hashed corpus pairs.");
}
