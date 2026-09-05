import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';

const drawerCss = readFileSync(
  join(process.cwd(), 'src/components/details-drawer/DetailsDrawer.module.css'),
  'utf8',
);

describe('DetailsDrawer visual contract', () => {
  it('uses the table overflow edge shadow direction and removes outer block borders', () => {
    const drawerRule = drawerCss.match(/\.drawer\s*\{([^}]*)\}/s)?.[1];
    const peekRule = drawerCss.match(
      /\.drawer\[data-variant='peek'\]\s*\{([^}]*)\}/s,
    )?.[1];

    expect(drawerRule).toContain('border-block: 0;');
    expect(drawerRule).toContain(
      'box-shadow: var(--data-table-frame-left-outset-shadow);',
    );
    expect(drawerRule).not.toContain('var(--shadow-overlay)');
    expect(peekRule).toContain('border-block: 0;');
    expect(peekRule).toContain('border-inline: 0;');
    expect(drawerCss).toMatch(
      /\.drawer\[data-variant='peek'\]\[data-position='end'\]\s*\{[^}]*border-inline-start:\s*1px solid hsl\(var\(--border-subtle\)\);/s,
    );
    expect(drawerCss).toMatch(
      /\.drawer\[data-variant='peek'\]\[data-position='start'\]\s*\{[^}]*border-inline-end:\s*1px solid hsl\(var\(--border-subtle\)\);/s,
    );
  });
});
