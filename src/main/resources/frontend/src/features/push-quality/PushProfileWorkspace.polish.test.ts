import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';

const styles = readFileSync(resolve(
  process.cwd(),
  'src/features/push-quality/PushProfileWorkspace.module.css',
), 'utf8');

describe('PushProfileWorkspace polish contracts', () => {
  it('does not apply the full-cell vertical inset twice to read-only accounting badges', () => {
    const readOnlyAccounting = styles.match(/\.readOnlyCell > \.tableAccountingModeValue\s*\{[^}]*\}/s)?.[0] ?? '';
    expect(readOnlyAccounting).toContain('display: flex');
    expect(readOnlyAccounting).toContain('align-items: center');
    expect(readOnlyAccounting).toContain('min-height: 0 !important');
  });

  it('wraps long summary values without collapsing their labels or the shared gap', () => {
    const fact = styles.match(/\.draftSummaryFacts > div\s*\{[^}]*\}/s)?.[0] ?? '';
    const value = styles.match(/\.draftSummaryFacts dd\s*\{[^}]*\}/s)?.[0] ?? '';
    expect(fact).toContain('grid-template-columns: minmax(0, 1fr) fit-content(55%)');
    expect(fact).toContain('gap: 8px');
    expect(value).toContain('overflow-wrap: anywhere');
  });

  it('keeps every formula group in one column regardless of the generic fieldset grid', () => {
    expect(styles).toMatch(
      /\.groupSelector\.formulaGroup\s*\{[^}]*grid-template-columns:\s*minmax\(0,\s*1fr\)/s,
    );
  });

  it('hides only the profile summary rail scrollbar while keeping the rail scrollable', () => {
    const workspace = styles.match(/\.workspace\s*\{[^}]*\}/s)?.[0] ?? '';
    const workspaceScrollbar = styles.match(
      /\.workspace::-webkit-scrollbar\s*\{[^}]*\}/s,
    )?.[0] ?? '';
    const summaryRail = styles.match(/\.draftSummaryRail\s*\{[^}]*\}/s)?.[0] ?? '';
    const summaryRailScrollbar = styles.match(
      /\.draftSummaryRail::-webkit-scrollbar\s*\{[^}]*\}/s,
    )?.[0] ?? '';

    expect(workspace).toContain('scrollbar-width: none');
    expect(workspace).toContain('overflow-y: auto');
    expect(workspaceScrollbar).toContain('display: none');
    expect(summaryRail).toContain('scrollbar-width: none');
    expect(summaryRail).not.toContain('overflow-y: hidden');
    expect(summaryRailScrollbar).toContain('display: none');
  });
});
