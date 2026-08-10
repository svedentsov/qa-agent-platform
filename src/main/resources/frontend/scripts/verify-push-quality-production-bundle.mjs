import { readdir, readFile } from 'node:fs/promises';
import { extname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const scriptsDirectory = fileURLToPath(new URL('.', import.meta.url));
const bundleDirectory = resolve(scriptsDirectory, '../../static/assets');
const scannedExtensions = new Set(['.js', '.mjs', '.cjs', '.css', '.html']);
const forbiddenMarkers = [
  'vi.mock(',
  'pushQualityTestHarness',
  'mockServiceWorker',
  'DEMO_PUSH_PROFILE_CATALOG',
  'MockPushSemanticProvider',
  'FaultPushSemanticProvider',
  'TestPushSemanticProvider',
  'Сохранено только в демонстрации',
  'Демо-черновик',
];

const collectFiles = async (directory) => {
  const entries = await readdir(directory, { withFileTypes: true });
  const nested = await Promise.all(entries.map(async (entry) => {
    const path = resolve(directory, entry.name);
    if (entry.isDirectory()) return collectFiles(path);
    return scannedExtensions.has(extname(entry.name)) ? [path] : [];
  }));
  return nested.flat();
};

const files = await collectFiles(bundleDirectory);
if (!files.some((file) => extname(file) === '.js')) {
  throw new Error(`Production bundle has no JavaScript assets: ${bundleDirectory}`);
}

const violations = [];
for (const file of files) {
  const content = await readFile(file, 'utf8');
  for (const marker of forbiddenMarkers) {
    if (content.includes(marker)) {
      violations.push(`${file}: ${marker}`);
    }
  }
}

if (violations.length > 0) {
  throw new Error(
    `Push Quality production bundle contains test/demo provider markers:\n${violations.join('\n')}`,
  );
}

console.log(`Verified Push Quality production bundle: ${files.length} assets, no test/demo providers.`);
