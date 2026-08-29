import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';

const readStyles = (fileName: string) => readFileSync(
  resolve(process.cwd(), `src/features/push-quality/${fileName}`),
  'utf8',
);

const readComponentStyles = (fileName: string) => readFileSync(
  resolve(process.cwd(), `src/components/${fileName}`),
  'utf8',
);

const readGlobalStyles = () => readFileSync(
  resolve(process.cwd(), 'src/index.css'),
  'utf8',
);

const rule = (source: string, selector: string): string => (
  source.match(new RegExp(`\\.${selector}\\s*\\{[^}]*\\}`, 's'))?.[0] ?? ''
);

describe('Push Quality page gutter contract', () => {
  it('uses one global 8px vertical gap for page-level content stacks', () => {
    const globalStyles = readGlobalStyles();
    const datasets = readStyles('PushDatasetsPage.module.css');
    const personalization = readStyles(
      'PushPersonalizationLabWorkspace.module.css',
    );
    const profiles = readStyles('PushProfileWorkspace.module.css');

    expect(globalStyles).toContain('--density-gap: 8px;');
    expect(globalStyles).toContain(
      '--app-page-vertical-gap: var(--density-gap);',
    );
    [datasets, personalization, profiles].forEach((styles) => {
      expect(rule(styles, 'workspace')).toContain(
        'row-gap: var(--app-page-vertical-gap);',
      );
    });
  });

  it('uses one 8px side gutter across the module shell and page workspaces', () => {
    const shell = readStyles('PushQualitySectionShell.module.css');
    const page = readStyles('PushQualityPage.module.css');
    const evaluators = readStyles('PushEvaluatorLibraryWorkspace.module.css');
    const datasets = readStyles('PushDatasetsPage.module.css');
    const dictionaries = readStyles('PushDictionariesWorkspace.module.css');
    const profiles = readStyles('PushProfileWorkspace.module.css');
    const overview = readStyles('PushOperationsOverview.module.css');
    const headerUtilities = readComponentStyles(
      'AppHeaderUtilities.module.css',
    );

    expect(shell.match(/--push-quality-page-gutter:\s*8px/g)).toHaveLength(2);
    expect(shell).not.toContain('--push-quality-page-gutter: 16px');
    expect(rule(shell, 'sectionNavigationActions'))
      .toContain('margin-right: var(--push-quality-page-gutter)');
    expect(shell).toContain('padding-inline: var(--push-quality-page-gutter)');
    expect(shell).not.toContain('margin-right: 16px');
    expect(rule(page, 'uploadAction')).toContain('justify-content: flex-end');
    expect(rule(headerUtilities, 'root')).toContain('right: 8px');
    expect(rule(page, 'body')).toContain('var(--page-side-padding)');
    expect(rule(page, 'referenceBody')).toContain('var(--page-side-padding)');
    expect(rule(page, 'historyWorkspace \\.historyToolbar'))
      .toContain('margin-inline: var(--page-side-padding)');
    expect(rule(page, 'historyTableFrame\\.historyTableFrame'))
      .toContain('margin-inline: var(--page-side-padding)');
    expect(rule(evaluators, 'globalCreatePanel'))
      .toContain('var(--page-side-padding)');
    expect(rule(evaluators, 'globalCatalogTable\\.globalCatalogTable'))
      .toContain('var(--page-side-padding)');
    expect(rule(datasets, 'workspace')).toContain('var(--page-side-padding)');
    expect(dictionaries)
      .toContain('margin: 8px var(--page-side-padding) 0;');
    expect(rule(profiles, 'workspace')).toContain('var(--page-side-padding)');
    expect(rule(overview, 'inner')).toContain('var(--page-side-padding)');
  });

  it('uses the global peek drawer geometry and header inset', () => {
    const drawerStyles = readComponentStyles(
      'details-drawer/DetailsDrawer.module.css',
    );
    const drawer = rule(drawerStyles, "drawer\\[data-variant='peek'\\]");
    const header = rule(
      drawerStyles,
      "drawer\\[data-variant='peek'\\] \\.drawerHeader",
    );

    expect(drawer).toContain('max-height: 100dvh');
    expect(drawer).toContain('border: 1px solid hsl(var(--border-subtle))');
    expect(header).toContain('padding-inline: 16px 8px');
    expect(readStyles('PushEvaluatorDetailsDrawer.module.css'))
      .not.toContain('.drawer {');
  });

  it('uses the global right-aligned drawer action bar', () => {
    const drawerStyles = readComponentStyles(
      'details-drawer/DetailsDrawer.module.css',
    );
    const actions = rule(drawerStyles, 'actionBar');

    expect(actions).toContain('justify-content: flex-end');
    expect(actions).toContain('padding: 8px');
    expect(actions).toContain(
      'border-top: 1px solid hsl(var(--border-subtle))',
    );
    expect(drawerStyles).toContain(
      'margin-inline: calc(0px - var(--details-drawer-content-padding, 16px))',
    );
    expect(readStyles('PushGlobalEvaluatorCatalogPage.module.css'))
      .not.toContain('.embeddedEditor .actions');
  });
});
