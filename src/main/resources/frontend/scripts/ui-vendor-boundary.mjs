import { existsSync, readdirSync, readFileSync } from 'node:fs';
import { extname, relative, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import ts from 'typescript';

const SCANNED_ROOTS = ['src', 'e2e', 'e2e-real'];
const SOURCE_EXTENSIONS = new Set(['.css', '.js', '.jsx', '.mjs', '.cjs', '.ts', '.tsx']);
const IMPORT_EXTENSIONS = new Set(['.js', '.jsx', '.mjs', '.cjs', '.ts', '.tsx']);
const SKIPPED_DIRECTORIES = new Set(['coverage', 'dist', 'node_modules', 'playwright-report', 'test-results']);

const forbiddenSpecifiers = [
  '@fluentui/',
  '@griffel/',
  '@tabster/',
  'tabster',
  'keyborg',
  '@ant-design/',
  'antd',
];

const sourcePatterns = [
  ['vendor package reference', /@fluentui\/|@griffel\/|@tabster\/|@ant-design\/|(?:^|[^\w-])tabster(?:[^\w-]|$)|(?:^|[^\w-])keyborg(?:[^\w-]|$)|(?:^|[^\w-])antd(?:[/'"]|$)/gim],
  ['removed adapter reference', /components[\\/]fluent|FluentThemeProvider|FluentProvider|isFluentMigrationPath/g],
  ['vendor selector or scope', /\.fui-[A-Za-z0-9_-]+|fluent-migration-scope/g],
  ['vendor CSS variable', /--(?:color(?:Neutral|Brand|Palette|StrokeFocus)|font(?:SizeBase|WeightSemibold|Family)|lineHeightBase|borderRadius|shadow\d)[A-Za-z0-9_-]*/g],
  ['vendor runtime token', /\btokens\.(?:color|font|lineHeight|borderRadius|shadow|spacing|strokeWidth|duration|curve)[A-Za-z0-9_]*/g],
  ['removed focus sentinel', /data-tabster|qa-tabster-dummy/g],
  ['removed bundle chunk', /vendor-fluent/g],
];

const normalizePath = (rootDirectory, filePath) => (
  relative(rootDirectory, filePath).replaceAll('\\', '/')
);

const collectFiles = (directory) => {
  if (!existsSync(directory)) return [];
  return readdirSync(directory, { withFileTypes: true }).flatMap((entry) => {
    if (SKIPPED_DIRECTORIES.has(entry.name)) return [];
    const filePath = resolve(directory, entry.name);
    return entry.isDirectory() ? collectFiles(filePath) : [filePath];
  });
};

const isForbiddenSpecifier = (specifier) => {
  const normalized = specifier.replaceAll('\\', '/');
  if (normalized.includes('/components/fluent') || normalized.startsWith('components/fluent')) {
    return true;
  }
  return forbiddenSpecifiers.some((candidate) => (
    candidate.endsWith('/')
      ? normalized.startsWith(candidate)
      : normalized === candidate || normalized.startsWith(`${candidate}/`)
  ));
};

const lineNumberAt = (source, offset) => source.slice(0, offset).split('\n').length;

const scanText = (rootDirectory, filePath, source, violations) => {
  for (const [rule, pattern] of sourcePatterns) {
    pattern.lastIndex = 0;
    for (const match of source.matchAll(pattern)) {
      violations.push({
        file: normalizePath(rootDirectory, filePath),
        line: lineNumberAt(source, match.index ?? 0),
        rule,
        symbol: match[0].trim(),
      });
    }
  }
};

const scanImports = (rootDirectory, filePath, source, violations) => {
  if (!IMPORT_EXTENSIONS.has(extname(filePath).toLowerCase())) return;
  for (const { fileName: specifier } of ts.preProcessFile(source, true, true).importedFiles) {
    if (isForbiddenSpecifier(specifier)) {
      violations.push({
        file: normalizePath(rootDirectory, filePath),
        line: 1,
        rule: 'forbidden UI import',
        symbol: specifier,
      });
    }
  }
};

export const collectUiVendorBoundary = (rootDirectory = process.cwd()) => {
  const absoluteRoot = resolve(rootDirectory);
  const sourceFiles = SCANNED_ROOTS.flatMap((directory) => (
    collectFiles(resolve(absoluteRoot, directory))
      .filter((filePath) => SOURCE_EXTENSIONS.has(extname(filePath).toLowerCase()))
  ));
  const infrastructureFiles = [
    'package.json',
    'package-lock.json',
    'vite.config.ts',
    ...collectFiles(resolve(absoluteRoot, 'patches')).map((filePath) => normalizePath(absoluteRoot, filePath)),
  ]
    .map((filePath) => resolve(absoluteRoot, filePath))
    .filter((filePath) => existsSync(filePath));
  const files = [...new Set([...sourceFiles, ...infrastructureFiles])];
  const violations = [];

  for (const filePath of files) {
    const source = readFileSync(filePath, 'utf8');
    scanText(absoluteRoot, filePath, source, violations);
    scanImports(absoluteRoot, filePath, source, violations);
    if (
      normalizePath(absoluteRoot, filePath) === 'package.json'
      && /"postinstall"\s*:\s*"[^"]*patch-package|"patch-package"\s*:/.test(source)
    ) {
      violations.push({
        file: 'package.json',
        line: lineNumberAt(source, source.search(/patch-package|postinstall/)),
        rule: 'orphaned patch infrastructure',
        symbol: 'patch-package/postinstall',
      });
    }
  }

  violations.sort((left, right) => (
    left.file.localeCompare(right.file)
      || left.line - right.line
      || left.rule.localeCompare(right.rule)
      || left.symbol.localeCompare(right.symbol)
  ));

  return {
    version: 1,
    scannedFiles: files.length,
    violations,
  };
};

export const formatUiVendorViolations = (violations) => violations
  .map(({ file, line, rule, symbol }) => `${file}:${line} [${rule}] ${symbol}`)
  .join('\n');

const invokedAsScript = process.argv[1]
  && resolve(process.argv[1]) === resolve(fileURLToPath(import.meta.url));

if (invokedAsScript) {
  const rootArgument = process.argv.find((argument) => argument.startsWith('--root='));
  const rootDirectory = rootArgument ? rootArgument.slice('--root='.length) : process.cwd();
  const result = collectUiVendorBoundary(rootDirectory);
  if (result.violations.length > 0) {
    throw new Error(`Forbidden UI vendor residue found:\n${formatUiVendorViolations(result.violations)}`);
  }
  process.stdout.write(`UI vendor boundary passed. scanned=${result.scannedFiles} violations=0\n`);
}
