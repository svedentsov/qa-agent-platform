import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';

const indexCss = readFileSync(resolve('src/index.css'), 'utf8');

const themeSpecificTokens = [
  '--foreground-subtle',
  '--interactive-foreground',
  '--interactive-foreground-hover',
  '--link-foreground',
  '--link-foreground-hover',
  '--surface-subtle',
  '--surface-elevated',
  '--border-strong',
  '--focus-ring',
  '--disabled-background',
  '--disabled-foreground',
  '--disabled-border',
  '--info',
  '--info-foreground',
  '--info-muted',
  '--info-border',
  '--success-muted',
  '--success-border',
  '--warning-muted',
  '--warning-border',
  '--destructive-muted',
  '--destructive-border',
  '--chart-1',
  '--chart-2',
  '--chart-3',
  '--chart-4',
  '--chart-5',
  '--chart-6',
  '--overlay',
  '--shadow-sm',
  '--shadow-surface',
  '--shadow-overlay',
] as const;

const structuralTokens = [
  '--radius-small',
  '--radius-medium',
  '--radius-circular',
  '--font-family-sans',
  '--font-family-mono',
  '--font-size-xs',
  '--font-size-sm',
  '--font-size-base',
  '--font-weight-semibold',
  '--line-height-snug',
  '--line-height-normal',
  '--focus-ring-width',
  '--focus-ring-offset',
] as const;

const definitionCount = (token: string): number => (
  [...indexCss.matchAll(new RegExp(`${token.replaceAll('-', '\\-')}\\s*:`, 'g'))].length
);

const lightThemeBlock = indexCss.match(/:root\s*\{([\s\S]*?)\n\}/)?.[1] ?? '';
const darkThemeBlock = indexCss.match(/:root\[data-color-mode="dark"\]\s*\{([\s\S]*?)\n\}/)?.[1] ?? '';

const hslToken = (block: string, token: string): [number, number, number] => {
  const match = block.match(new RegExp(`${token}:\\s*([\\d.]+)\\s+([\\d.]+)%\\s+([\\d.]+)%`));
  if (!match) throw new Error(`Missing numeric HSL value for ${token}`);
  return [Number(match[1]), Number(match[2]), Number(match[3])];
};

const relativeLuminance = ([hue, saturationPercent, lightnessPercent]: [number, number, number]): number => {
  const saturation = saturationPercent / 100;
  const lightness = lightnessPercent / 100;
  const chroma = (1 - Math.abs(2 * lightness - 1)) * saturation;
  const intermediate = chroma * (1 - Math.abs((hue / 60) % 2 - 1));
  const offset = lightness - chroma / 2;
  const [red, green, blue] = hue < 60
    ? [chroma, intermediate, 0]
    : hue < 120
      ? [intermediate, chroma, 0]
      : hue < 180
        ? [0, chroma, intermediate]
        : hue < 240
          ? [0, intermediate, chroma]
          : hue < 300
            ? [intermediate, 0, chroma]
            : [chroma, 0, intermediate];
  const linear = [red + offset, green + offset, blue + offset].map((channel) => (
    channel <= 0.04045
      ? channel / 12.92
      : ((channel + 0.055) / 1.055) ** 2.4
  ));
  return linear[0] * 0.2126 + linear[1] * 0.7152 + linear[2] * 0.0722;
};

const contrastRatio = (
  foreground: [number, number, number],
  background: [number, number, number],
): number => {
  const first = relativeLuminance(foreground);
  const second = relativeLuminance(background);
  return (Math.max(first, second) + 0.05) / (Math.min(first, second) + 0.05);
};

describe('platform semantic token contract', () => {
  it.each(themeSpecificTokens)('%s has explicit light and dark definitions', (token) => {
    expect(definitionCount(token)).toBeGreaterThanOrEqual(2);
  });

  it.each(structuralTokens)('%s is defined globally', (token) => {
    expect(definitionCount(token)).toBeGreaterThanOrEqual(1);
  });

  it('keeps interactive text independent from theme fill color', () => {
    expect(indexCss).toContain('--link-foreground: var(--interactive-foreground)');
    expect(indexCss).not.toMatch(/--link-foreground:\s*var\(--primary\)/);
    expect(contrastRatio(
      hslToken(lightThemeBlock, '--interactive-foreground'),
      hslToken(lightThemeBlock, '--background'),
    )).toBeGreaterThanOrEqual(4.5);
    expect(contrastRatio(
      hslToken(darkThemeBlock, '--interactive-foreground'),
      hslToken(darkThemeBlock, '--background'),
    )).toBeGreaterThanOrEqual(4.5);
  });
});

describe('application frame contract', () => {
  it('frames the viewport shell with the shared one-pixel subtle border', () => {
    const rootLayoutRule = indexCss.match(/^#root-layout\s*\{([^}]*)\}/m)?.[1] ?? '';

    expect(rootLayoutRule).toMatch(/box-sizing:\s*border-box/);
    expect(rootLayoutRule).toMatch(/border:\s*1px\s+solid\s+hsl\(var\(--border-subtle\)\)/);
  });
});
