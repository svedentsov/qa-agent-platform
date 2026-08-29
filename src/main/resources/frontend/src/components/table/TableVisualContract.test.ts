import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';

const globalStyles = readFileSync(join(process.cwd(), 'src/index.css'), 'utf8');
const tableStyles = readFileSync(
  join(process.cwd(), 'src/components/table/styles/Table.module.css'),
  'utf8',
);
const toggleGroupStyles = readFileSync(
  join(process.cwd(), 'src/components/toggle-group/styles/ToggleGroup.module.css'),
  'utf8',
);
const tableStatusFilterStyles = readFileSync(
  join(process.cwd(), 'src/components/table-toolbar/molecules/TableStatusFilterTabs.module.css'),
  'utf8',
);
const pushQualityRowNextStyles = readFileSync(
  join(process.cwd(), 'src/features/push-quality/PushQualityRowNextPage.module.css'),
  'utf8',
);

describe('DataTable visual contract', () => {
  it('applies shared, theme-aware side depth to the frame, not its content', () => {
    expect(globalStyles).toContain('--data-table-frame-left-shadow:');
    expect(globalStyles).toContain('--data-table-frame-right-shadow:');
    expect(globalStyles).toMatch(
      /--data-table-frame-left-shadow:\s*inset 6px 0 9px -7px/s,
    );
    expect(globalStyles).toMatch(
      /--data-table-frame-right-shadow:\s*inset -6px 0 10px -7px/s,
    );
    expect(tableStyles).toMatch(
      /\.tableScrollRoot\.tableScrollRoot::before\s*\{[^}]*box-shadow: var\(--data-table-frame-left-shadow\);/s,
    );
    expect(tableStyles).toMatch(
      /\.tableScrollRoot\.tableScrollRoot::after\s*\{[^}]*box-shadow: var\(--data-table-frame-right-shadow\);/s,
    );
    expect(tableStyles).toMatch(
      /\[data-overflow-left\]::before,[\s\S]*\[data-overflow-right\]::after\s*\{[^}]*opacity:\s*1;/s,
    );
    expect(tableStyles).not.toMatch(
      /\.tableContent\s*\{[^}]*box-shadow:/s,
    );
  });

  it('keeps column resize affordances hidden outside their narrow hover area', () => {
    expect(tableStyles).toMatch(
      /\.columnResizer::after\s*\{[^}]*opacity:\s*0;/s,
    );
    expect(tableStyles).toMatch(
      /\.columnResizer:hover::after,[\s\S]*\.columnResizer\[data-resizing='true'\]::after\s*\{[^}]*opacity:\s*1;/s,
    );
    expect(tableStyles).toMatch(
      /\.columnResizer\s*\{[^}]*cursor:\s*col-resize;/s,
    );
    expect(tableStyles).toMatch(
      /\.headerGrid > \.headerDragSlot:last-child \.columnResizer\s*\{[^}]*inset-inline-end:\s*0;/s,
    );
    expect(tableStyles).toMatch(
      /\.headerGrid > \.headerDragSlot:last-child \.columnResizer::after\s*\{[^}]*inset-inline-start:\s*auto;[^}]*inset-inline-end:\s*0;/s,
    );
  });

  it('reuses the table side-depth tokens for horizontally scrolling toggle navigation', () => {
    expect(toggleGroupStyles).toMatch(
      /\.toggleGroupNav::before,[\s\S]*?\.toggleGroupNav::after\s*\{[^}]*width:\s*20px;/s,
    );
    expect(toggleGroupStyles).toMatch(
      /\.toggleGroupNav::before\s*\{[^}]*box-shadow:\s*var\(--data-table-frame-left-shadow\);/s,
    );
    expect(toggleGroupStyles).toMatch(
      /\.toggleGroupNav::after\s*\{[^}]*box-shadow:\s*var\(--data-table-frame-right-shadow\);/s,
    );
    expect(toggleGroupStyles).toMatch(
      /\.toggleGroupNav\[data-overflow-start='true'\]::before,[\s\S]*?\.toggleGroupNav\[data-overflow-end='true'\]::after\s*\{[^}]*opacity:\s*1;/s,
    );
  });

  it('keeps positive toggle counts dark and moves the table filter frame with its indicator', () => {
    expect(toggleGroupStyles).toMatch(
      /\.toggleGroupNav \[data-count-positive='true'\]\s*\{[^}]*background:\s*rgb\(15 23 42\);[^}]*color:\s*rgb\(248 250 252\);/s,
    );
    expect(toggleGroupStyles).toMatch(
      /\.toggleGroupNav \[data-count-positive='false'\]\s*\{[^}]*background:\s*hsl\(var\(--muted\)\);[^}]*color:\s*hsl\(var\(--muted-foreground\)\);/s,
    );
    expect(tableStatusFilterStyles).toMatch(
      /\.tabs \[role='tab'\]\s*\{[^}]*border:\s*1px solid transparent;/s,
    );
    expect(tableStatusFilterStyles).toMatch(
      /\.nav \[data-toggle-group-nav-scroller='true'\] > div > \[aria-hidden='true'\]\s*\{[^}]*border:\s*1px solid hsl\(var\(--border-subtle\)\);/s,
    );
    expect(tableStatusFilterStyles).toMatch(
      /\.tabs \[role='tab'\]\[aria-selected='true'\]\s*\{[^}]*border-color:\s*transparent;/s,
    );
  });

  it('matches toggle count geometry to grouped table metric badges', () => {
    expect(toggleGroupStyles).toMatch(
      /\.toggleGroupNav \[data-tab-count\]\s*\{[^}]*padding:\s*1px 8px;[^}]*font-size:\s*12px;[^}]*line-height:\s*1\.25;/s,
    );
    expect(toggleGroupStyles).not.toMatch(
      /\.toggleGroupNav \[data-tab-count\]\s*\{[^}]*(?:min-width:\s*24px|height:\s*24px);/s,
    );
    expect(pushQualityRowNextStyles).toMatch(
      /\.familyHeader strong\s*\{[^}]*padding:\s*1px 8px;[^}]*font-size:\s*12px;/s,
    );
  });
});
