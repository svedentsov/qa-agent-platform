import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';

const userMenuStyles = readFileSync(resolve(
  'src/components/UserMenu.module.css',
), 'utf8');
const headerUtilitiesStyles = readFileSync(resolve(
  'src/components/AppHeaderUtilities.module.css',
), 'utf8');

const rule = (source: string, selector: string): string => (
  source.match(new RegExp(`\\.${selector}\\s*\\{[^}]*\\}`, 's'))?.[0] ?? ''
);

describe('UserMenu header geometry', () => {
  it('aligns the visible avatar with the shared 8px viewport inset', () => {
    expect(rule(headerUtilitiesStyles, 'root')).toContain('right: 8px');
    expect(rule(userMenuStyles, 'userButton'))
      .toContain('justify-content: flex-end');
    expect(rule(userMenuStyles, 'userButton'))
      .toContain('padding: 0');
  });
});
