import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';

const globalStyles = readFileSync(resolve('src/index.css'), 'utf8');
const toggleGroupStyles = readFileSync(resolve(
  'src/components/toggle-group/styles/ToggleGroup.module.css',
), 'utf8');

describe('platform interactive cursor contract', () => {
  it('keeps the default arrow on clickable controls and their contents', () => {
    expect(globalStyles).toContain('--interactive-cursor: default');
    expect(globalStyles).toMatch(
      /:where\([\s\S]*?a\[href\][\s\S]*?button[\s\S]*?\[role="tab"\][\s\S]*?\) \* \{\s*cursor: var\(--interactive-cursor\) !important;/,
    );
  });

  it('does not show a hand while using or dragging ToggleGroupNav', () => {
    expect(toggleGroupStyles).not.toMatch(/cursor:\s*(?:pointer|grab|grabbing)\s*;/);
    expect(toggleGroupStyles.match(
      /cursor:\s*var\(--interactive-cursor, default\);/g,
    )).toHaveLength(3);
  });
});
