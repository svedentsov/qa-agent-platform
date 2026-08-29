import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';

const css = (name: string) => readFileSync(resolve(
  process.cwd(),
  `src/features/push-quality/${name}`,
), 'utf8');

const auditCss = css('PushQualityPage.module.css');
const rowCss = css('PushQualityRowNextPage.module.css');
const datasetCss = css('PushDatasetsPage.module.css');

describe('insight-aware Push Quality responsive and theme contract', () => {
  it('uses global semantic tokens for rails in both light and dark themes', () => {
    expect(auditCss).toContain(
      '--push-summary-rail-background: hsl(var(--surface-subtle))',
    );
    expect(auditCss).toContain(
      '--push-summary-rail-muted: hsl(var(--muted-foreground))',
    );
    expect(rowCss).toContain(
      '--push-row-decision-rail-background: hsl(var(--surface-subtle))',
    );
    expect(rowCss).toContain(
      '--push-row-decision-rail-muted: hsl(var(--muted-foreground))',
    );
    expect(auditCss).not.toMatch(
      /--push-summary-rail-(?:background|muted):\s*rgb\(/,
    );
    expect(rowCss).not.toMatch(
      /--push-row-decision-rail-(?:background|muted):\s*rgb\(/,
    );
  });

  it('keeps dedicated narrow layouts for upload, row detail and datasets', () => {
    expect(auditCss).toMatch(/@media \(max-width: 840px\)/);
    expect(rowCss).toMatch(/@media \(max-width: 849px\)/);
    expect(datasetCss).toMatch(/container:\s*dataset-page\s*\/\s*inline-size/);
    expect(datasetCss).toMatch(/@container dataset-page \(max-width: 720px\)/);
  });

  it('lets both row detail modes use the full available page width', () => {
    expect(rowCss).toMatch(
      /\.body\s*\{[^}]*width:\s*100%;[^}]*margin:\s*0;/s,
    );
    expect(rowCss).not.toContain('width: min(100%, 1680px)');
  });

  it('limits the message title link hit area to the rendered text', () => {
    expect(rowCss).toMatch(
      /\.summaryCellLink\s*\{[^}]*display:\s*inline-block;[^}]*width:\s*auto;[^}]*max-width:\s*100%;/s,
    );
  });

  it('honours reduced-motion preferences on the audit and row screens', () => {
    expect(auditCss).toMatch(/@media \(prefers-reduced-motion: reduce\)/);
    expect(rowCss).toMatch(/@media \(prefers-reduced-motion: reduce\)/);
  });
});
