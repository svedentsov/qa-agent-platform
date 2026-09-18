import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';

const readStyles = (fileName: string) => readFileSync(
  resolve(process.cwd(), `src/features/push-quality/${fileName}`),
  'utf8',
);

const readTableStyles = () => readFileSync(
  resolve(process.cwd(), 'src/components/table/styles/Table.module.css'),
  'utf8',
);

const readConfirmationStyles = () => readFileSync(
  resolve(process.cwd(), 'src/components/confirmation/ConfirmationDialog.module.css'),
  'utf8',
);

const readTableSortStyles = () => readFileSync(
  resolve(process.cwd(), 'src/components/table-toolbar/molecules/TableSortControl.module.css'),
  'utf8',
);

const readDrawerStyles = () => readFileSync(
  resolve(process.cwd(), 'src/components/details-drawer/DetailsDrawer.module.css'),
  'utf8',
);

const readRowNextStyles = () => readStyles('PushQualityRowNextPage.module.css');

describe('Push Quality quiet focus appearance', () => {
  it('keeps breadcrumb backgrounds transparent while links are pressed', () => {
    const source = readStyles('PushQualitySectionShell.module.css');
    const activeRule = source.match(
      /\.breadcrumbs :is\(a, button\):active\s*\{[^}]*\}/s,
    )?.[0] ?? '';

    expect(activeRule).toContain('background: transparent');
    expect(activeRule).not.toContain('var(--muted)');
  });

  it('does not mimic hover underlines during keyboard matrix navigation', () => {
    const source = readRowNextStyles();
    const focusRule = source.match(
      /\.resultTrigger:focus-visible \.resultTriggerLabel,[\s\S]*?\}/,
    )?.[0] ?? '';
    const hoverRule = source.match(
      /\.resultTrigger:hover \.resultTriggerLabel,[\s\S]*?\}/,
    )?.[0] ?? '';

    expect(focusRule).toContain('text-decoration-line: none');
    expect(focusRule).not.toContain('underline');
    expect(hoverRule).toContain('color: inherit');
    expect(hoverRule).not.toContain('--interactive-foreground-hover');
    expect(hoverRule).toContain('text-decoration: underline');
  });

  it('removes rectangular focus frames while preserving a subtle keyboard cue', () => {
    const source = readStyles('PushQualitySectionShell.module.css');

    expect(source).toContain("data-push-quality-focus-appearance='quiet'");
    expect(source).toMatch(/:focus-visible\)[^{]*\{[^}]*outline:\s*none !important/s);
    expect(source).toMatch(/box-shadow:\s*inset 0 -1px 0/s);
  });

  it('also quiets focusable table viewports and cells without hiding form focus', () => {
    const source = readStyles('PushQualitySectionShell.module.css');
    const explicitFocusRule = source.match(
      /\[tabindex\]:not\(input\):not\(textarea\):not\(select\):not\(\[role='separator'\]\):focus-visible\)[^{]*\{[^}]*\}/s,
    )?.[0] ?? '';

    expect(explicitFocusRule).toContain('outline: none !important');
    expect(explicitFocusRule).toContain('box-shadow: inset 0 -1px 0');
  });

  it('does not draw a focus stroke around a selected score sector', () => {
    const source = readStyles('PushQualityPage.module.css');
    const focusRule = source.match(
      /\.scoreGroupHexagonFill\[data-interactive='true'\]:focus,[\s\S]*?\}/,
    )?.[0] ?? '';

    expect(focusRule).toContain('outline: none');
    expect(focusRule).toContain('stroke: none');
    expect(focusRule).not.toContain('stroke-width');
  });

  it('keeps a visible platform focus ring on the shared drawer close button', () => {
    const source = readDrawerStyles();
    const focusRule = source.match(
      /\.drawer button:focus-visible\s*\{[^}]*\}/s,
    )?.[0] ?? '';

    expect(focusRule).toContain('outline: 2px solid hsl(var(--ring))');
    expect(focusRule).toContain('outline-offset: -2px');
  });

  it('uses the same quiet cue for the shared column drawer close button', () => {
    const source = readTableStyles();
    const focusRule = source.match(
      /\.columnSettingsCloseButton:focus-visible\s*\{[^}]*\}/s,
    )?.[0] ?? '';

    expect(focusRule).toContain('outline: none');
    expect(focusRule).toContain('background: hsl(var(--accent))');
    expect(focusRule).toContain('box-shadow: none');
  });

  it('does not frame the automatically focused confirmation action', () => {
    const source = readConfirmationStyles();
    const focusRule = source.match(
      /\.actions button:focus-visible\s*\{[^}]*\}/s,
    )?.[0] ?? '';

    expect(focusRule).toContain('outline: none');
    expect(focusRule).toContain('box-shadow: inset 0 -1px 0');
  });

  it('keeps portal table menus free of a thick rectangular focus frame', () => {
    const tableSource = readTableStyles();
    const sortSource = readTableSortStyles();
    const menuFocusRule = tableSource.match(
      /\.menuItem:focus-visible\s*\{[^}]*\}/s,
    )?.[0] ?? '';
    const sortFocusRule = sortSource.match(
      /\.option:focus-visible\s*\{[^}]*\}/s,
    )?.[0] ?? '';

    for (const focusRule of [menuFocusRule, sortFocusRule]) {
      expect(focusRule).toContain('outline: none');
      expect(focusRule).toContain('box-shadow: inset 0 -1px 0');
      expect(focusRule).not.toContain('inset 0 0 0 2px');
    }
  });
});
