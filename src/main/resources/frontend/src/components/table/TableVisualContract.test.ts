import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';


const globalStyles = readFileSync(join(process.cwd(), 'src/index.css'), 'utf8');
const tableStyles = readFileSync(
  join(process.cwd(), 'src/components/table/styles/Table.module.css'),
  'utf8',
);
const badgeStyles = readFileSync(
  join(process.cwd(), 'src/components/elements/Badge.module.css'),
  'utf8',
);
const inlineEditableSelectStyles = readFileSync(
  join(process.cwd(), 'src/components/table/styles/InlineEditableSelect.module.css'),
  'utf8',
);
const pushProfileWorkspaceStyles = readFileSync(
  join(process.cwd(), 'src/features/push-quality/PushProfileWorkspace.module.css'),
  'utf8',
);
const pushProfileWorkspaceSource = readFileSync(
  join(process.cwd(), 'src/features/push-quality/profile/PushProfileDraftEditor.tsx'),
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
  it('uses the traffic-light semantic palette for shared status badges', () => {
    expect(badgeStyles).toMatch(
      /\.badge\[data-variant='success'\]\s*\{[^}]*--badge-background:\s*hsl\(var\(--success-muted\)\);[^}]*--badge-foreground:\s*hsl\(var\(--success\)\);/s,
    );
    expect(badgeStyles).toMatch(
      /\.badge\[data-variant='warning'\]\s*\{[^}]*--badge-background:\s*hsl\(var\(--warning-muted\)\);/s,
    );
    expect(badgeStyles).toMatch(
      /\.badge\[data-variant='danger'\]\s*\{[^}]*--badge-background:\s*hsl\(var\(--destructive-muted\)\);[^}]*--badge-foreground:\s*hsl\(var\(--destructive\)\);/s,
    );
    expect(pushProfileWorkspaceSource).toContain(
      "tone={member.participatesInCalculation ? 'success' : 'danger'}",
    );
    expect(pushProfileWorkspaceSource).toContain(
      "tone={row.participatesInCalculation ? 'info' : 'neutral'}",
    );
  });

  it('draws separators across the entire row, including unused column space', () => {
    expect(tableStyles).toMatch(/\.tableContent\s*\{[^}]*display: flex;[^}]*align-items: stretch;/s);
    expect(tableStyles).toMatch(/\.tableRow\s*\{[^}]*grid-template-columns: inherit;[^}]*width: 100%;/s);
    expect(tableStyles).toMatch(/\.tableRow::after\s*\{[^}]*inset-inline: 0;[^}]*border-bottom: 1px solid hsl\(var\(--border-subtle\)\);/s);
  });

  it('lets an in-frame footer own the final body boundary', () => {
    expect(tableStyles).toMatch(
      /\.tableScrollRoot:has\(> \.tableFooter\)[\s\S]*?\.tableContent > :last-child > \.tableRow:last-child[\s\S]*?border-bottom-color:\s*transparent;/s,
    );
  });

  it('extends row hover feedback across the full table width', () => {
    expect(tableStyles).toMatch(
      /\.tableRow\s*\{[^}]*width: 100%;[^}]*background-color: transparent;[^}]*transition: background-color 0\.1s ease;/s,
    );
    expect(tableStyles).toMatch(
      /\.tableRow:hover\s*\{[^}]*background-color: hsl\(var\(--accent\) \/ 0\.5\);/s,
    );
    expect(tableStyles).not.toMatch(/\.tableRow:hover\s*>\s*div\s*\{/s);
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

  it('keeps profile tables in row presentation', () => {
    expect(pushProfileWorkspaceSource).not.toMatch(/\bresponsiveCards\b/);
    expect(tableStyles).toMatch(
      /@container data-table \(max-width: 800px\)\s*\{[\s\S]*?\.tableScrollRoot\.tableScrollRoot\.responsiveCards/s,
    );
    expect(tableStyles).toMatch(
      /\.responsiveCards \.tableContainer\.tableContainer\s*\{[\s\S]*?overflow-x:\s*visible;[\s\S]*?overflow-y:\s*visible;/s,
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
    expect(pushProfileWorkspaceStyles).toMatch(
      /\.groupTableCountLink\s*\{[^}]*padding-inline-start:\s*0\.25rem;/s,
    );
    expect(pushProfileWorkspaceStyles).toMatch(
      /\.groupChecksSummary\s*\{[^}]*color:\s*var\(--data-table-cell-color\)\s*!important;/s,
    );
  });

  it('uses the shared inline-value hover frame and excludes choice controls', () => {
    expect(tableStyles).toMatch(
      /\.dataTableLayout \.cell:not\(\.checkboxCell\):not\(\.cellCenter\)[\s\S]*?:where\([\s\S]*?input:not\(\[type='checkbox'\]\):not\(\[type='radio'\]\):not\(\[type='range'\]\),[\s\S]*?textarea[\s\S]*?\)\s*\{[^}]*border-color:\s*transparent;[^}]*background-color:\s*transparent;/s,
    );
    expect(tableStyles).toMatch(
      /:where\([\s\S]*?input:not\(\[type='checkbox'\]\):not\(\[type='radio'\]\):not\(\[type='range'\]\):not\(\[readonly\]\):not\(:disabled\),[\s\S]*?textarea:not\(\[readonly\]\):not\(:disabled\)[\s\S]*?\):hover\s*\{[^}]*border-color:\s*hsl\(var\(--border\)\);[^}]*background-color:\s*hsl\(var\(--muted\)\s*\/\s*0\.38\);/s,
    );
    expect(tableStyles).toMatch(
      /:where\(button:has\(> \[data-table-status-badge='true'\]\)\)\s*\{[^}]*border:\s*1px solid transparent;[^}]*transition:\s*border-color 120ms ease-out, background-color 120ms ease-out;/s,
    );
    expect(tableStyles).toMatch(
      /:where\(button:has\(> \[data-table-status-badge='true'\]\)\):hover[^\{]*\{[^}]*border-color:\s*transparent\s*!important;[^}]*background-color:\s*hsl\(var\(--muted\)\s*\/\s*0\.38\);/s,
    );
    expect(tableStyles).toMatch(
      /:where\([\s\S]*?select,[\s\S]*?\[role='button'\]\[aria-haspopup='listbox'\],[\s\S]*?\[role='switch'\],[\s\S]*?button\[aria-pressed\][\s\S]*?\):hover:not\(:focus\):not\(:disabled\):not\(\[aria-disabled='true'\]\)\s*\{[^}]*border-color:\s*transparent\s*!important;/s,
    );
    expect(pushProfileWorkspaceStyles).not.toMatch(/\.tableStatusToggle:hover\s*\{/s);
    expect(pushProfileWorkspaceStyles).not.toMatch(/\.groupTableSelect:hover\s*\{/s);
  });

  it('lets designated controls occupy the complete table-cell hit area', () => {
    expect(tableStyles).toMatch(
      /\.dataTableLayout \.cell > \[data-table-cell-control='true'\]\s*\{[^}]*display:\s*flex;[^}]*align-self:\s*stretch;[^}]*align-items:\s*center;[^}]*max-width:\s*none\s*!important;[^}]*min-height:\s*calc\(100% \+ 0\.5rem\);[^}]*width:\s*calc\(100% \+ 0\.5rem\)\s*!important;[^}]*margin:\s*-0\.25rem;/s,
    );
    expect(pushProfileWorkspaceSource.match(/data-table-cell-control="true"/g)).toHaveLength(9);
  });

  it('lets aggregation selects use the complete table-cell hit area', () => {
    expect(inlineEditableSelectStyles).toMatch(
      /\.cellControl\s*\{[^}]*display:\s*flex;[^}]*width:\s*100%;[^}]*height:\s*100%;[^}]*align-items:\s*stretch;/s,
    );
    expect(inlineEditableSelectStyles).toMatch(
      /\.cellControl \.trigger\s*\{[^}]*flex:\s*1 1 auto;[^}]*width:\s*100%;[^}]*min-height:\s*100%;/s,
    );
    expect(pushProfileWorkspaceSource.match(/tableCellControl/g)).toHaveLength(3);
  });

  it('shares parameterized score-boundary styles between profile tables', () => {
    expect(tableStyles).toMatch(
      /\.dataTableLayout \[data-table-boundaries-cell='true'\]\s*\{[^}]*--table-boundaries-cell-padding-inline:\s*0\.25rem;[^}]*display:\s*flex;[^}]*align-items:\s*stretch;/s,
    );
    expect(tableStyles).toMatch(
      /\[data-table-boundaries-trigger='true'\]\s*\{[^}]*grid-template-columns:\s*max-content max-content max-content;[^}]*min-height:\s*var\(--table-boundaries-control-height\);/s,
    );
    expect(tableStyles).toMatch(
      /:global\(\[data-table-boundaries-editor='true'\]\)\s*\{[^}]*--table-boundaries-editor-columns:\s*repeat\(2, minmax\(0, 1fr\)\);[^}]*grid-template-columns:\s*var\(--table-boundaries-editor-columns\);/s,
    );
    expect(tableStyles).toMatch(
      /:global\(\[data-table-boundaries-editor='true'\]\[data-table-boundaries-editor-columns='3'\]\)\s*\{[^}]*--table-boundaries-editor-columns:\s*repeat\(3, minmax\(0, 1fr\)\);/s,
    );
    expect(tableStyles).toMatch(
      /\[data-table-boundaries-cell='true'\]\[data-table-boundaries-muted='true'\][\s\S]*?\[data-table-boundaries-trigger='true'\]\s*\{[^}]*opacity:\s*0\.5;/s,
    );
    expect(pushProfileWorkspaceStyles).not.toMatch(
      /\.(?:boundariesCell|boundariesRangeTrigger|boundariesEditor|boundaryBadge|boundaryInput)\b/s,
    );
    expect(pushProfileWorkspaceSource).toContain('data-table-boundaries-cell="true"');
    expect(pushProfileWorkspaceSource).toContain('editorMode="popover"');
    expect(pushProfileWorkspaceSource).not.toContain('PUSH_SCORE_POPOVER_ALL_FIELDS');
    expect(pushProfileWorkspaceSource).toContain(
      'popoverFields = PUSH_SCORE_POPOVER_TRANSITION_FIELDS',
    );
  });

  it('aligns editable group values with their column headers', () => {
    expect(pushProfileWorkspaceStyles).toMatch(
      /\.groupTableInput,[\s\S]*?\.thresholdCellInput\s*\{[^}]*padding-inline-start:\s*0;/s,
    );
    expect(pushProfileWorkspaceStyles).toMatch(
      /\.evaluatorTableSelect\s*\{[^}]*width:\s*100%;[^}]*justify-content:\s*flex-start;[^}]*text-align:\s*left;/s,
    );
    expect(pushProfileWorkspaceStyles).toMatch(
      /\.tableAggregationValue\s*\{[^}]*box-sizing:\s*border-box;[^}]*align-items:\s*center;[^}]*padding-inline:\s*0\.25rem;/s,
    );
    expect(pushProfileWorkspaceSource.match(/styles\.tableAggregationValue/g)).toHaveLength(2);
    expect(pushProfileWorkspaceStyles).toMatch(
      /\.tableAccountingModeValue\s*\{[^}]*border:\s*0\s*!important;[^}]*height:\s*100%;[^}]*min-height:\s*calc\(100%\s*\+\s*0\.5rem\)\s*!important;[^}]*padding-inline:\s*0\.25rem;/s,
    );
    expect(pushProfileWorkspaceSource).toMatch(
      /tableAccountingModeValue[\s\S]*?data-table-cell-control="true"[\s\S]*?aria-pressed=\{row\.participatesInCalculation\}/s,
    );
  });

  it('centers the group check-count link inside its table row', () => {
    expect(pushProfileWorkspaceSource).toMatch(
      /className=\{`\$\{styles\.groupTableCountLink\} \$\{styles\.groupChecksSummary\}`\}[\s\S]*?data-table-cell-control="true"[\s\S]*?data-button-height="auto"/s,
    );
    expect(pushProfileWorkspaceStyles).toMatch(
      /\.groupTableCountLink\s*\{[^}]*height:\s*calc\(100%\s*\+\s*0\.5rem\);[^}]*min-height:\s*calc\(100%\s*\+\s*0\.5rem\);[^}]*max-height:\s*none;/s,
    );
  });

  it('allocates free table width to names before descriptions', () => {
    expect(pushProfileWorkspaceSource).toContain(
      "const PROFILE_GROUP_NAME_COLUMN_WIDTH = 'minmax(162px, max-content)';",
    );
    expect(pushProfileWorkspaceSource).toContain(
      "const PROFILE_EVALUATOR_NAME_COLUMN_WIDTH = 'minmax(240px, max-content)';",
    );
    expect(pushProfileWorkspaceSource).toContain(
      "const PROFILE_GROUP_DESCRIPTION_COLUMN_WIDTH = 'minmax(240px, 1fr)';",
    );
    expect(pushProfileWorkspaceSource).toContain(
      "const PROFILE_EVALUATOR_DESCRIPTION_COLUMN_WIDTH = 'minmax(240px, 1fr)';",
    );
    expect(pushProfileWorkspaceSource).toMatch(
      /width: PROFILE_GROUP_NAME_COLUMN_WIDTH,\s*stretch: false,/s,
    );
    expect(pushProfileWorkspaceSource).toMatch(
      /width: PROFILE_GROUP_DESCRIPTION_COLUMN_WIDTH,\s*stretch: true,/s,
    );
    expect(pushProfileWorkspaceSource).toMatch(
      /width: PROFILE_EVALUATOR_NAME_COLUMN_WIDTH,\s*stretch: false,/s,
    );
    expect(pushProfileWorkspaceSource).toMatch(
      /width: PROFILE_EVALUATOR_DESCRIPTION_COLUMN_WIDTH,\s*stretch: true,/s,
    );
  });

  it('keeps blocking controls centered and compact inside the shared cell', () => {
    expect(pushProfileWorkspaceStyles).toMatch(
      /\.blockingCell\s*\{[^}]*min-height:\s*0;[^}]*gap:\s*0;/s,
    );
    expect(pushProfileWorkspaceStyles).toMatch(
      /\.blockingCell\s*>\s*\.groupTableSwitch\s+label\s*\{[^}]*display:\s*flex;[^}]*height:\s*100%;[^}]*min-height:\s*0;[^}]*align-items:\s*center;[^}]*padding-block:\s*0;/s,
    );
    expect(pushProfileWorkspaceStyles).toMatch(
      /\.blockingThresholdCell\s+\.thresholdCellInput\s*\{[^}]*flex:\s*0\s+0\s+36px;[^}]*width:\s*36px;[^}]*max-width:\s*36px;/s,
    );
    expect(pushProfileWorkspaceStyles).toMatch(
      /\.blockingThresholdCell\s*\{[^}]*padding-inline:\s*0;/s,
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
