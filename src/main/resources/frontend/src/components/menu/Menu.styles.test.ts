import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';

const menuCss = readFileSync(
  join(process.cwd(), 'src/components/menu/styles/Menu.module.css'),
  'utf8',
);

describe('global table context-menu styles', () => {
  it('keeps every menu action on the shared 32px row rhythm', () => {
    const itemRule = menuCss.match(/\.menuItem\s*\{([^}]*)\}/s)?.[1] ?? '';

    expect(itemRule).toMatch(/height:\s*32px;/);
    expect(itemRule).toMatch(/min-height:\s*32px;/);
    expect(itemRule).toMatch(/max-height:\s*32px;/);
    expect(itemRule).toMatch(/box-sizing:\s*border-box;/);
  });

  it('draws dividers without adding vertical space between actions', () => {
    const dividerRule = menuCss.match(/\.menuDivider\s*\{([^}]*)\}/s)?.[1] ?? '';
    const lineRule = menuCss.match(/\.menuDivider::after\s*\{([^}]*)\}/s)?.[1] ?? '';

    expect(dividerRule).toMatch(/height:\s*0;/);
    expect(dividerRule).toMatch(/margin:\s*0;/);
    expect(dividerRule).toMatch(/overflow:\s*visible;/);
    expect(lineRule).toMatch(/height:\s*1px;/);
    expect(lineRule).toMatch(/inset-inline:\s*0\.75rem;/);
  });
});
