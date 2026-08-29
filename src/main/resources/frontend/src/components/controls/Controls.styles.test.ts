import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';

const componentRoot = join(process.cwd(), 'src/components/controls');
const cssSources = [
  'RadioGroup/RadioGroup.module.css',
  'Switch/Switch.module.css',
  'Slider/Slider.module.css',
].map((file) => readFileSync(join(componentRoot, file), 'utf8'));
const componentSources = [
  'RadioGroup/RadioGroup.tsx',
  'Switch/Switch.tsx',
  'Slider/Slider.tsx',
].map((file) => readFileSync(join(componentRoot, file), 'utf8'));

describe('platform advanced control styles', () => {
  it('keeps mobile targets at 44px and provides explicit focus states', () => {
    cssSources.forEach((css) => {
      expect(css).toContain('@media (max-width: 767px)');
      expect(css).toMatch(/min-block-size:\s*44px/);
      expect(css).toContain(':focus-visible');
    });
  });

  it('supports theme tokens, reduced motion and Windows forced colors', () => {
    cssSources.forEach((css) => {
      expect(css).toMatch(/hsl\(var\(--(?:foreground|primary|muted|ring)/);
      expect(css).toContain('@media (prefers-reduced-motion: reduce)');
      expect(css).toContain('@media (forced-colors: active)');
      expect(css).not.toMatch(/#[0-9a-f]{3,8}\b/i);
      expect(css).not.toMatch(/transition:\s*all\b/);
    });
  });

  it('uses logical geometry and contains no inline-style escape hatch', () => {
    const css = cssSources.join('\n');
    const components = componentSources.join('\n');

    expect(css).toMatch(/(?:margin|padding|inset)-inline/);
    expect(css).not.toMatch(/(?:margin|padding|inset|border)-(?:left|right)\b/);
    expect(components).not.toMatch(/\bstyle\s*=/);
  });
});
