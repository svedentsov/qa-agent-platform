import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, isAbsolute, join, relative, resolve } from 'node:path';
import { describe, expect, it } from 'vitest';
import {
  collectUiVendorBoundary,
  formatUiVendorViolations,
} from '../../scripts/ui-vendor-boundary.mjs';

const writeFixture = (root: string, path: string, source: string): void => {
  const filePath = join(root, path);
  mkdirSync(dirname(filePath), { recursive: true });
  writeFileSync(filePath, source, 'utf8');
};

describe('UI vendor architecture boundary', () => {
  it('keeps the complete frontend on the canonical platform UI', () => {
    const result = collectUiVendorBoundary(resolve('.'));
    expect(result.violations, formatUiVendorViolations(result.violations)).toEqual([]);
  });

  it('reports package, adapter and style residue with exact paths', () => {
    const fixtureRoot = mkdtempSync(join(tmpdir(), 'ui-vendor-boundary-'));
    const vendorPackage = ['@', 'flue', 'ntui/react-components'].join('');
    const removedAdapter = ['../components/', 'flue', 'nt/AppButton'].join('');
    const vendorSelector = ['.', 'f', 'ui-Button'].join('');
    const vendorVariable = ['--color', 'NeutralForeground1'].join('');

    try {
      writeFixture(
        fixtureRoot,
        'src/pages/BadPage.tsx',
        `import { Button } from '${vendorPackage}';\nexport { Button };`,
      );
      writeFixture(
        fixtureRoot,
        'src/pages/AdapterPage.tsx',
        `export { AppButton } from '${removedAdapter}';`,
      );
      writeFixture(
        fixtureRoot,
        'src/pages/BadPage.module.css',
        `${vendorSelector} { color: var(${vendorVariable}); }`,
      );

      const result = collectUiVendorBoundary(fixtureRoot);
      expect(result.violations.map(({ file }) => file)).toEqual(expect.arrayContaining([
        'src/pages/AdapterPage.tsx',
        'src/pages/BadPage.module.css',
        'src/pages/BadPage.tsx',
      ]));
      expect(result.violations.map(({ rule }) => rule)).toEqual(expect.arrayContaining([
        'forbidden UI import',
        'removed adapter reference',
        'vendor CSS variable',
        'vendor selector or scope',
      ]));
    } finally {
      const absoluteTemporaryRoot = resolve(tmpdir());
      const cleanupRelativePath = relative(absoluteTemporaryRoot, resolve(fixtureRoot));
      if (cleanupRelativePath.startsWith('..') || isAbsolute(cleanupRelativePath)) {
        throw new Error(`Refusing to clean unexpected fixture path: ${fixtureRoot}`);
      }
      rmSync(fixtureRoot, { recursive: true, force: true });
    }
  });
});
