import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';

const globalStyles = readFileSync(join(process.cwd(), 'src/index.css'), 'utf8');
const tableStyles = readFileSync(
  join(process.cwd(), 'src/components/table/styles/Table.module.css'),
  'utf8',
);
const pushProfileWorkspaceStyles = readFileSync(
  join(process.cwd(), 'src/features/push-quality/PushProfileWorkspace.module.css'),
  'utf8',
);
const scrollAreaStyles = readFileSync(
  join(process.cwd(), 'src/components/scroll/organisms/StorybookScrollArea.module.css'),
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
const pushQualityPageStyles = readFileSync(
  join(process.cwd(), 'src/features/push-quality/PushQualityPage.module.css'),
  'utf8',
);

describe('DataTable visual contract', () => {
  it('draws separators across the entire row, including unused column space', () => {
    expect(tableStyles).toMatch(/\.tableContent\s*\{[^}]*display: flex;[^}]*align-items: stretch;/s);
    expect(tableStyles).toMatch(/\.tableRow\s*\{[^}]*grid-template-columns: inherit;[^}]*width: 100%;/s);
    expect(tableStyles).toMatch(/\.tableRow::after\s*\{[^}]*inset-inline: 0;[^}]*border-bottom: 1px solid hsl\(var\(--border-subtle\)\);/s);
  });

  it('keeps the header separator continuous through the full table width', () => {
    expect(tableStyles).toMatch(
      /\.headerGrid\s*\{[^}]*position: sticky;[^}]*top: 0;[^}]*z-index: 10;/s,
    );
    expect(tableStyles).toMatch(
      /\.headerGrid::after\s*\{[^}]*position: absolute;[^}]*inset-inline: 0;[^}]*bottom: 0;[^}]*border-bottom: 1px solid hsl\(var\(--border-subtle\)\);/s,
    );
  });

  it('restores the shared hover affordance for clickable table ranges', () => {
    expect(tableStyles).toMatch(
      /\.tableRange\s*\{[^}]*text-underline-offset:\s*2px;/s,
    );
    expect(tableStyles).toMatch(
      /button:hover \.tableRange,[\s\S]*?button:focus-visible \.tableRange\s*\{[^}]*text-decoration:\s*underline;/s,
    );
  });

  it('uses one global title contract for table sections and grouped table legends', () => {
    expect(globalStyles).toMatch(
      /--table-section-title-font-size:\s*20px;/s,
    );
    expect(globalStyles).toMatch(
      /--table-section-title-font-weight:\s*var\(--font-weight-medium\);/s,
    );
    expect(globalStyles).toMatch(
      /--table-section-title-line-height:\s*1\.3;/s,
    );
    expect(globalStyles).toMatch(
      /--table-section-title-letter-spacing:\s*-0\.01em;/s,
    );
    expect(globalStyles).toMatch(
      /\[data-table-section-heading="true"\]\.table-section-heading\s*>\s*:where\(h2, h3\),[\s\S]*?\[data-table-section-title="true"\]\s*\{[^}]*font-size:\s*var\(--table-section-title-font-size,\s*var\(--font-size-base\)\);[^}]*font-weight:\s*var\(--table-section-title-font-weight,\s*var\(--font-weight-semibold\)\);[^}]*line-height:\s*var\(--table-section-title-line-height,\s*var\(--line-height-snug\)\);[^}]*letter-spacing:\s*var\(--table-section-title-letter-spacing,\s*normal\);/s,
    );
    expect(pushQualityPageStyles).not.toMatch(
      /\.trendTableCard \.sectionHeading h2\s*\{|\.auditTablesStack \.sectionHeading h2\s*\{/s,
    );
  });

  it('applies shared, theme-aware side depth to the frame, not its content', () => {
    expect(globalStyles).toContain('--data-table-frame-left-shadow:');
    expect(globalStyles).toContain('--data-table-frame-right-shadow:');
    expect(globalStyles).toMatch(
      /--data-table-frame-left-shadow:\s*inset 6px 0 9px -7px/s,
    );
    expect(globalStyles).toMatch(
      /--data-table-frame-right-shadow:\s*inset -6px 0 10px -7px/s,
    );
    expect(scrollAreaStyles).toMatch(
      /\.horizontalShadowLeft\s*\{[^}]*box-shadow: var\(--data-table-frame-left-shadow\);/s,
    );
    expect(scrollAreaStyles).toMatch(
      /\.horizontalShadowRight\s*\{[^}]*box-shadow: var\(--data-table-frame-right-shadow\);/s,
    );
    expect(scrollAreaStyles).toMatch(
      /\.root\[data-overflow-left\]\s*>\s*\.horizontalShadowLeft,[\s\S]*?\.root\[data-overflow-right\]\s*>\s*\.horizontalShadowRight\s*\{[^}]*opacity:\s*1;/s,
    );
    expect(tableStyles).not.toMatch(
      /\.tableScrollRoot\.tableScrollRoot\s*>\s*\.tableContainer::(?:before|after)/s,
    );
    expect(tableStyles).not.toMatch(
      /\.tableContent\s*\{[^}]*box-shadow:/s,
    );
    expect(globalStyles).toMatch(
      /body\s+\[data-table-footer="true"\]\s*\{[^}]*box-shadow:\s*none;/s,
    );
    expect(globalStyles).toMatch(
      /--data-table-vertical-scroll-max-height:\s*364px;/s,
    );
    expect(tableStyles).toMatch(
      /\.tableScrollRoot\.verticalScroll\s*\{[^}]*max-height:\s*var\(--data-table-vertical-scroll-max-height,\s*364px\);/s,
    );
  });

  it('keeps the compact footer typography aligned with the table header', () => {
    expect(globalStyles).toMatch(
      /--data-table-header-font-size:\s*var\(--data-table-cell-font-size\);/s,
    );
    expect(globalStyles).toMatch(
      /--data-table-header-font-weight:\s*var\(--data-table-cell-font-weight\);/s,
    );
    expect(globalStyles).toMatch(
      /--data-table-header-line-height:\s*var\(--data-table-cell-line-height\);/s,
    );
    expect(tableStyles).toMatch(
      /\.dataTableLayout\s*\{[^}]*font-family:\s*var\(--data-table-cell-font-family\);[^}]*font-size:\s*var\(--data-table-cell-font-size\);[^}]*font-weight:\s*var\(--data-table-cell-font-weight\);[^}]*line-height:\s*var\(--data-table-cell-line-height\);/s,
    );
    expect(tableStyles).toMatch(
      /\.headerCell\s*\{[^}]*font-family:\s*var\(--data-table-cell-font-family\);[^}]*font-size:\s*var\(--data-table-header-font-size,\s*0\.8rem\);[^}]*font-weight:\s*var\(--data-table-header-font-weight,\s*var\(--data-table-cell-font-weight\)\);[^}]*line-height:\s*var\(--data-table-header-line-height,\s*var\(--data-table-cell-line-height\)\);/s,
    );
    expect(tableStyles).toMatch(
      /\.pagination\s*\{[^}]*font-family:\s*var\(--data-table-cell-font-family\);[^}]*font-size:\s*var\(--data-table-pagination-compact-font-size,\s*var\(--data-table-cell-font-size\)\);[^}]*font-weight:\s*var\(--data-table-cell-font-weight\);[^}]*line-height:\s*var\(--data-table-cell-line-height\);/s,
    );
    expect(globalStyles).toMatch(
      /--data-table-pagination-compact-font-size:\s*var\(--data-table-header-font-size\);/s,
    );
  });

  it('keeps table values left-aligned through the shared contract', () => {
    expect(globalStyles).toMatch(
      /--data-table-cell-content-justify-content:\s*flex-start;/s,
    );
    expect(globalStyles).toMatch(
      /--data-table-cell-content-text-align:\s*left;/s,
    );
    expect(tableStyles).toMatch(
      /\.cell\s*\{[^}]*justify-content:\s*var\(--data-table-cell-content-justify-content,\s*flex-start\);[^}]*text-align:\s*var\(--data-table-cell-content-text-align,\s*left\);/s,
    );
    expect(tableStyles).toMatch(
      /\.dataTableLayout \.cell:not\(\.checkboxCell\):not\(\.cellCenter\)[\s\S]*?:where\(button, input, select, textarea, \[role='button'\]\)\s*\{[^}]*justify-content:\s*var\(--data-table-cell-content-justify-content,\s*flex-start\);[^}]*text-align:\s*var\(--data-table-cell-content-text-align,\s*left\);/s,
    );
    expect(tableStyles).toMatch(
      /\.dataTableLayout \.cell:not\(\.checkboxCell\):not\(\.cellCenter\)[\s\S]*?:where\(button, input, select, textarea, \[role='button'\]\)\s*\{[^}]*color:\s*inherit;[^}]*font-family:\s*inherit;[^}]*font-size:\s*inherit;[^}]*font-weight:\s*inherit;[^}]*line-height:\s*inherit;/s,
    );
    expect(pushProfileWorkspaceStyles).not.toMatch(
      /\.groupTableNumberInput\s*\{[^}]*text-align:\s*(?:right|center);/s,
    );
    expect(pushProfileWorkspaceStyles).not.toMatch(
      /\.groupTableCountLink\s*\{[^}]*justify-content:\s*flex-end;|\.groupTableCountLink\s*\{[^}]*text-align:\s*(?:right|center);/s,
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
    expect(globalStyles).toMatch(
      /body\s+\[data-toggle-group-nav="true"\]::before,[\s\S]*?body\s+\[data-toggle-group-nav="true"\]::after\s*\{[^}]*width:\s*20px;/s,
    );
    expect(globalStyles).toMatch(
      /body\s+\[data-toggle-group-nav="true"\]::before\s*\{[^}]*box-shadow:\s*var\(--data-table-frame-left-shadow\);/s,
    );
    expect(globalStyles).toMatch(
      /body\s+\[data-toggle-group-nav="true"\]::after\s*\{[^}]*box-shadow:\s*var\(--data-table-frame-right-shadow\);/s,
    );
    expect(globalStyles).toMatch(
      /body\s+\[data-toggle-group-nav="true"\]\[data-overflow-start="true"\]::before,[\s\S]*?body\s+\[data-toggle-group-nav="true"\]\[data-overflow-end="true"\]::after\s*\{[^}]*opacity:\s*1;/s,
    );
    expect(globalStyles).toMatch(
      /body\s+\[data-toggle-group-nav-scroller="true"\]\s*\{[^}]*overflow-x:\s*auto;[^}]*scroll-behavior:\s*smooth;[^}]*scroll-padding-inline:\s*32px;/s,
    );
  });

  it('gives every table filtering slot the shared intrinsic-width rail', () => {
    expect(globalStyles).toMatch(
      /body\s+\[data-table-toolbar="true"\]\[data-table-toolbar-layout="table"\][\s\S]*?>\s*\[data-table-toolbar-filter-region="true"\]\s*\{[^}]*min-width:\s*0;[^}]*flex:\s*1 1 auto;[^}]*overflow:\s*hidden;/s,
    );
    expect(globalStyles).toMatch(
      /body\s+\[data-table-toolbar="true"\]\[data-table-toolbar-layout="table"\][\s\S]*?\[data-table-toolbar-filter-region="true"\][\s\S]*?\[data-table-filter-control="true"\]\s*\{[^}]*flex:\s*0 0 auto;[^}]*max-width:\s*none;/s,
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
    expect(globalStyles).toMatch(
      /body\s+\[data-table-status-filter="true"\][\s\S]*?\[data-toggle-group-nav-scroller="true"\][\s\S]*?>\s*div\s*>\s*\[aria-hidden="true"\]\s*\{[^}]*border:\s*1px solid hsl\(var\(--border-subtle\)\);/s,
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
