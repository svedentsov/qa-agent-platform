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

  it('bounds long menus to the viewport and keeps their content scrollable', () => {
    const menuRule = menuCss.match(/\.menu\s*\{([^}]*)\}/s)?.[1] ?? '';
    const labelRule = menuCss.match(/\.menuItemLabel\s*\{([^}]*)\}/s)?.[1] ?? '';

    expect(menuRule).toMatch(/max-width:\s*min\(24rem, calc\(100vw - 1rem\)\);/);
    expect(menuRule).toMatch(/max-height:\s*calc\(100vh - 1rem\);/);
    expect(menuRule).toMatch(/overflow-y:\s*auto;/);
    expect(labelRule).toMatch(/min-width:\s*0;/);
    expect(labelRule).toMatch(/text-overflow:\s*ellipsis;/);
  });

  it('provides deliberate focus and reduced-motion states without transition-all', () => {
    const focusRule = menuCss.match(/\.menuItem:focus\s*\{([^}]*)\}/s)?.[1] ?? '';
    const focusVisibleRule = menuCss.match(
      /\.menuItem:focus-visible\s*\{([^}]*)\}/s,
    )?.[1] ?? '';

    expect(focusRule).toMatch(/outline:\s*none;/);
    expect(focusRule).not.toMatch(/background(?:-color)?:/);
    expect(focusVisibleRule).toMatch(/outline:\s*none;/);
    expect(focusVisibleRule).toMatch(/box-shadow:\s*inset 0 -1px 0/);
    expect(focusVisibleRule).not.toMatch(/outline:\s*2px/);
    expect(menuCss).toContain('.menuButton:focus-visible');
    expect(menuCss).toContain('@media (prefers-reduced-motion: reduce)');
    expect(menuCss).not.toMatch(/transition:\s*all\b/);
  });
});
