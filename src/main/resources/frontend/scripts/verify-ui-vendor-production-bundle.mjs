import { readdir, readFile } from 'node:fs/promises';
import { extname, relative, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const scriptsDirectory = fileURLToPath(new URL('.', import.meta.url));
const defaultBundleDirectory = resolve(scriptsDirectory, '../../static/assets');
const bundleArgument = process.argv.find((argument) => argument.startsWith('--bundle-dir='));
const bundleDirectory = bundleArgument
  ? resolve(process.cwd(), bundleArgument.slice('--bundle-dir='.length))
  : defaultBundleDirectory;
const scannedExtensions = new Set(['.css', '.html', '.js', '.json', '.map', '.mjs', '.cjs']);
const forbiddenPatterns = [
  ['Fluent package/runtime', /@fluentui\/|FluentProvider|FluentThemeProvider|vendor-fluent/gi],
  ['Griffel package/runtime', /@griffel\/|__griffel|makeStyles\(/gi],
  ['Tabster package/runtime', /@tabster\/|data-tabster|qa-tabster-dummy|\btabster\b/gi],
  ['Ant Design package/runtime', /@ant-design\/|(?:^|[^\w-])antd(?:[/'".]|$)|\.ant-(?:btn|card|drawer|form|input|modal|select|spin|table)\b/gim],
  ['removed Fluent selector', /\.fui-[A-Za-z0-9_-]+/g],
  ['removed Fluent token', /--(?:color(?:Neutral|Brand|Palette|StrokeFocus)|font(?:SizeBase|WeightSemibold|Family)|lineHeightBase|borderRadius|shadow\d)[A-Za-z0-9_-]*/g],
];

const collectFiles = async (directory) => {
  const entries = await readdir(directory, { withFileTypes: true });
  const nested = await Promise.all(entries.map(async (entry) => {
    const path = resolve(directory, entry.name);
    if (entry.isDirectory()) return collectFiles(path);
    return scannedExtensions.has(extname(entry.name).toLowerCase()) ? [path] : [];
  }));
  return nested.flat();
};

const files = await collectFiles(bundleDirectory);
if (!files.some((file) => ['.js', '.mjs', '.cjs'].includes(extname(file).toLowerCase()))) {
  throw new Error(`Production bundle has no JavaScript assets: ${bundleDirectory}`);
}

const violations = [];
for (const file of files) {
  const content = await readFile(file, 'utf8');
  for (const [rule, pattern] of forbiddenPatterns) {
    pattern.lastIndex = 0;
    const match = pattern.exec(content);
    if (match) {
      violations.push(`${relative(bundleDirectory, file)} [${rule}] ${match[0]}`);
    }
  }
}

if (violations.length > 0) {
  throw new Error(`Production bundle contains forbidden UI vendor residue:\n${violations.join('\n')}`);
}

process.stdout.write(`UI production bundle boundary passed. assets=${files.length} violations=0\n`);
