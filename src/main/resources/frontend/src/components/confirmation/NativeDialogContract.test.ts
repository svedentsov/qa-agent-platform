import { existsSync, readdirSync, readFileSync } from 'node:fs';
import { extname, join, relative, resolve } from 'node:path';
import { describe, expect, it } from 'vitest';

const SOURCE_ROOT = [
  resolve(process.cwd(), 'src'),
  resolve(process.cwd(), 'src/main/resources/frontend/src'),
].find((candidate) => existsSync(join(candidate, 'main.tsx')));

if (!SOURCE_ROOT) {
  throw new Error('Frontend source root was not found');
}
const SOURCE_EXTENSIONS = new Set(['.js', '.jsx', '.ts', '.tsx']);
const TEST_FILE_PATTERN = /\.(?:test|spec)\.[cm]?[jt]sx?$/;
const NATIVE_DIALOG_PATTERNS = [
  {
    label: 'alert/confirm/prompt',
    pattern: /(^|[^\w.])(alert|confirm|prompt)\s*\(/m,
  },
  {
    label: 'window.alert/window.confirm/window.prompt',
    pattern: /\b(?:window|globalThis|self)\s*\.\s*(?:alert|confirm|prompt)\s*\(/m,
  },
];
const BEFORE_UNLOAD_PATTERN = /\b(?:beforeunload|onbeforeunload)\b/m;
const AUDITED_UNLOAD_GUARD = 'features/push-quality/PushDictionariesWorkspace.tsx';
const EVALUATOR_UNLOAD_GUARD = 'features/push-quality/usePushEvaluatorDraftGuard.ts';

const applicationSourceFiles = (directory: string): string[] => (
  readdirSync(directory, { withFileTypes: true }).flatMap((entry) => {
    const path = join(directory, entry.name);
    if (entry.isDirectory()) {
      return applicationSourceFiles(path);
    }
    if (
      !SOURCE_EXTENSIONS.has(extname(entry.name))
      || TEST_FILE_PATTERN.test(entry.name)
    ) {
      return [];
    }
    return [path];
  })
);

describe('native browser dialog contract', () => {
  it('keeps production source on application-owned dialogs', () => {
    const violations = applicationSourceFiles(SOURCE_ROOT).flatMap((path) => {
      const source = readFileSync(path, 'utf8');
      return NATIVE_DIALOG_PATTERNS
        .filter(({ pattern }) => pattern.test(source))
        .map(({ label }) => `${relative(SOURCE_ROOT, path)}: ${label}`);
    });

    expect(violations).toEqual([]);
  });

  it('limits the native unload guard to audited unsaved dictionary and evaluator drafts', () => {
    const guardedFiles = applicationSourceFiles(SOURCE_ROOT)
      .filter(path => BEFORE_UNLOAD_PATTERN.test(readFileSync(path, 'utf8')))
      .map(path => relative(SOURCE_ROOT, path).replaceAll('\\', '/'));

    expect(guardedFiles.sort()).toEqual([AUDITED_UNLOAD_GUARD, EVALUATOR_UNLOAD_GUARD].sort());

    const guardedSource = readFileSync(
      resolve(SOURCE_ROOT, AUDITED_UNLOAD_GUARD),
      'utf8',
    );
    expect(guardedSource).toContain("window.addEventListener('beforeunload', warnBeforeUnload)");
    expect(guardedSource).toContain("window.removeEventListener('beforeunload', warnBeforeUnload)");
    expect(guardedSource).toContain('event.preventDefault()');
    expect(guardedSource).toContain("event.returnValue = ''");
    expect(guardedSource).toContain('confirmAction({');
    const evaluatorGuard = readFileSync(resolve(SOURCE_ROOT, EVALUATOR_UNLOAD_GUARD), 'utf8');
    expect(evaluatorGuard).toContain("window.removeEventListener('beforeunload', warnBeforeUnload)");
    expect(evaluatorGuard).toContain('if (!dirty) return undefined');
    expect(evaluatorGuard).toContain('confirmAction({');
  });
});
