import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';

const globalCss = readFileSync(join(process.cwd(), 'src/index.css'), 'utf8');
const componentCss = [
  'src/components/containers/PageHeader.module.css',
  'src/components/containers/SectionHeader.module.css',
  'src/components/fluent/AppFluent.module.css',
  'src/features/chat/App.module.css',
].map((path) => [path, readFileSync(join(process.cwd(), path), 'utf8')] as const);

const directProducerCss = [
  'src/features/tms/pages/styles/shared.module.css',
  'src/features/knowledge/components/KnowledgePageHeader.module.css',
].map((path) => [path, readFileSync(join(process.cwd(), path), 'utf8')] as const);

describe('global page-header styles', () => {
  it('defines the shared inner-header design tokens', () => {
    expect(globalCss).toContain('--app-page-header-font-family: var(--font-family-sans);');
    expect(globalCss).toContain('--app-page-header-title-font-size: 14px;');
    expect(globalCss).toContain('--app-page-header-title-font-weight: 500;');
    expect(globalCss).toContain('--app-page-header-title-line-height: 20px;');
    expect(globalCss).toContain('--app-page-header-meta-font-size: 12px;');
    expect(globalCss).toContain('--app-page-header-meta-font-weight: 400;');
    expect(globalCss).toContain('--app-page-header-meta-line-height: 18px;');
    expect(globalCss).toContain('--app-page-header-outer-gap: 8px;');
    expect(globalCss).toContain('--app-page-header-compact-rail-height: 40px;');
    expect(globalCss).toContain('--app-page-header-actions-gap: 4px;');
  });

  it('defines glass chrome once at the global opt-in boundary', () => {
    expect(globalCss).toMatch(
      /:where\(\[data-app-page-header="true"\]\)\s*\{[^}]*background-color:\s*hsl\(var\(--background\)\s*\/\s*var\(--app-page-header-background-alpha\)\);[^}]*box-shadow:\s*var\(--app-page-header-divider\);[^}]*backdrop-filter:\s*blur\(var\(--app-page-header-backdrop-blur\)\);/s,
    );
  });

  it('keeps the 48px rule scoped to compact page headers', () => {
    expect(globalCss).toContain('--app-page-header-height: 48px;');
    const compactRule = globalCss.match(
      /\[data-page-header-layout="compact"\]\)\s*\{([^}]*)\}/s,
    )?.[1] ?? '';

    expect(compactRule).toMatch(/height:\s*var\(--app-page-header-height\);/);
    expect(compactRule).toMatch(/min-height:\s*var\(--app-page-header-height\);/);
    expect(compactRule).not.toContain('max-height');
  });

  it('enforces title and metadata typography through stable slots', () => {
    const titleRule = globalCss.match(
      /\[data-app-page-header="true"\]\s+\[data-app-page-header-title="true"\]\s*\{([^}]*)\}/s,
    )?.[1] ?? '';
    const metaRule = globalCss.match(
      /\[data-app-page-header="true"\]\s+\[data-app-page-header-meta="true"\]\s*\{([^}]*)\}/s,
    )?.[1] ?? '';

    expect(titleRule).toMatch(/font-family:\s*var\(--app-page-header-font-family\);/);
    expect(titleRule).toMatch(/font-size:\s*var\(--app-page-header-title-font-size\);/);
    expect(titleRule).toMatch(/font-weight:\s*var\(--app-page-header-title-font-weight\);/);
    expect(titleRule).toMatch(/line-height:\s*var\(--app-page-header-title-line-height\);/);
    expect(titleRule).toMatch(/overflow:\s*hidden;/);
    expect(titleRule).toMatch(/text-overflow:\s*ellipsis;/);
    expect(titleRule).toMatch(/white-space:\s*nowrap;/);
    expect(globalCss).toMatch(
      /\[data-app-page-header-title="true"\]\s+:where\(h1,\s*h2,\s*h3,\s*h4,\s*h5,\s*h6\)/,
    );

    expect(metaRule).toMatch(/font-size:\s*var\(--app-page-header-meta-font-size\);/);
    expect(metaRule).toMatch(/font-weight:\s*var\(--app-page-header-meta-font-weight\);/);
    expect(metaRule).toMatch(/line-height:\s*var\(--app-page-header-meta-line-height\);/);
  });

  it('clips overflowing descriptions without a white fade mask', () => {
    const fluentCss = componentCss.find(([path]) => (
      path.endsWith('AppFluent.module.css')
    ))?.[1] ?? '';
    const descriptionRule = fluentCss.match(
      /\.description\s*>\s*\*\s*\{([^}]*)\}/s,
    )?.[1] ?? '';

    expect(descriptionRule).toMatch(/overflow:\s*hidden;/);
    expect(descriptionRule).toMatch(/text-overflow:\s*ellipsis;/);
    expect(descriptionRule).toMatch(/white-space:\s*nowrap;/);
    expect(descriptionRule).not.toMatch(/mask-image/);
  });

  it('keeps positioning local and applies the inner rail only to compact headers', () => {
    const baseRule = globalCss.match(
      /:where\(\[data-app-page-header="true"\]\)\s*\{([^}]*)\}/s,
    )?.[1] ?? '';

    expect(baseRule).not.toMatch(/\bposition\s*:/);
    expect(baseRule).not.toMatch(/\bz-index\s*:/);
    expect(globalCss).toMatch(
      /\[data-page-header-layout="compact"\][^}]*>\s*:is\([^}]*min-height:\s*var\(--app-page-header-compact-rail-height\);/s,
    );
    expect(globalCss).not.toMatch(
      /\[data-page-header-layout="stacked"\][^{]*\{[^}]*(?:height|min-height):/s,
    );
  });

  it.each(componentCss)('%s consumes the shared title and spacing tokens', (_path, css) => {
    expect(css).toContain('var(--app-page-header-font-family)');
    expect(css).toContain('var(--app-page-header-title-font-size)');
    expect(css).toContain('var(--app-page-header-title-font-weight)');
    expect(css).toContain('var(--app-page-header-title-line-height)');
    expect(css).toContain('var(--app-page-header-meta-font-size)');
    expect(css).toContain('var(--app-page-header-meta-font-weight)');
    expect(css).toContain('var(--app-page-header-meta-line-height)');
    expect(css).toContain('var(--app-page-header-outer-gap)');
    expect(css).toContain('var(--app-page-header-actions-gap)');
  });

  it.each(directProducerCss)('%s consumes the shared action spacing token', (_path, css) => {
    expect(css).toContain('var(--app-page-header-actions-gap)');
  });
});
