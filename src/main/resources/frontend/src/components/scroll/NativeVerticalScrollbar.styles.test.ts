import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';

const readFrontendFile = (path: string) => readFileSync(join(process.cwd(), path), 'utf8');

const globalCss = readFrontendFile('src/index.css');
const overlayCss = readFrontendFile('src/components/scroll/organisms/ScrollOverlay.module.css');
const overlaySource = readFrontendFile('src/components/scroll/organisms/ScrollOverlay.tsx');
const scrollAreaCss = readFrontendFile('src/components/scroll/organisms/StorybookScrollArea.module.css');

describe('native vertical scrollbar contract', () => {
  it('does not hide or repaint every vertical scrollbar globally', () => {
    expect(globalCss).not.toMatch(/\.customScrollbar\b/);
    expect(globalCss).not.toMatch(/\*\s*\{[^}]*scrollbar-(?:color|width)\s*:/s);
    expect(globalCss).not.toMatch(/\*::-webkit-scrollbar/);
    expect(globalCss).not.toMatch(/-ms-overflow-style\s*:/);
  });

  it('defines one opt-in compact skin for browser-native scrollbars', () => {
    expect(globalCss).toMatch(
      /\[data-native-scrollbar-appearance='compact']\s*\{[^}]*--native-scrollbar-size:\s*9px;[^}]*scrollbar-width:\s*thin;/s,
    );
    expect(globalCss).toMatch(
      /\[data-native-scrollbar-appearance='compact']::-webkit-scrollbar-thumb\s*\{[^}]*border:\s*3px solid transparent;[^}]*border-radius:\s*var\(--native-scrollbar-size\);/s,
    );
    expect(globalCss).toMatch(/\[data-native-scrollbar-appearance='compact']::-webkit-scrollbar-thumb:hover\s*\{/);
  });

  it('keeps ScrollOverlay vertical overflow native and customizes horizontal overflow only', () => {
    expect(overlayCss).toMatch(/\.container\s*\{[^}]*overflow-y:\s*auto;/s);
    expect(overlayCss).toMatch(/\.container::-webkit-scrollbar:horizontal\s*\{[^}]*height:\s*0;/s);
    expect(overlayCss).not.toMatch(/scrollbar-width\s*:\s*none/);
    expect(overlayCss).not.toMatch(/\.overlayVertical\b/);
    expect(overlaySource).toContain('data-native-scrollbar-appearance="compact"');
    expect(overlaySource).toContain('data-native-vertical-scrollbar="true"');
    expect(overlaySource).not.toMatch(
      /hideVerticalScrollbar|verticalOverlay|verticalScrollbarVariant|verticalMarkers|onVerticalMarkerClick/,
    );
  });

  it('opts the shared sidebar and table viewport into the compact native skin', () => {
    expect(scrollAreaCss).toMatch(/\.viewport\s*\{[^}]*overflow-y:\s*auto;/s);
    expect(scrollAreaCss).not.toMatch(/scrollbar-(?:color|width)\s*:/);
    expect(scrollAreaCss).not.toMatch(/::-webkit-scrollbar/);
    expect(readFrontendFile('src/components/scroll/organisms/StorybookScrollArea.tsx')).toContain(
      'data-native-scrollbar-appearance="compact"',
    );
  });
});
