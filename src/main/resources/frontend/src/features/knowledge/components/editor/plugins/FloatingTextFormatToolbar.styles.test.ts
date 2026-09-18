import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';

const toolbarStyles = readFileSync(resolve(
  'src/features/knowledge/components/editor/plugins/FloatingTextFormatToolbar.module.css',
), 'utf8');
const drawerStyles = readFileSync(resolve(
  'src/components/details-drawer/DetailsDrawer.module.css',
), 'utf8');
const editorToolbarStyles = readFileSync(resolve(
  'src/features/knowledge/components/editor/EditorToolbar.module.css',
), 'utf8');
const toolbarSource = readFileSync(resolve(
  'src/features/knowledge/components/editor/plugins/FloatingTextFormatToolbarPlugin.tsx',
), 'utf8');
const markdownSurfaceStyles = readFileSync(resolve(
  'src/components/shared/atoms/MarkdownSurface.css',
), 'utf8');

const readLayer = (styles: string, selector: string): number => {
  const rule = styles.match(new RegExp(`\\.${selector}\\s*\\{([^}]*)\\}`, 's'))?.[1];
  const layer = rule?.match(/z-index:\s*(\d+)\s*;/)?.[1];

  if (layer == null) {
    throw new Error(`Missing numeric z-index for .${selector}`);
  }

  return Number(layer);
};

describe('FloatingTextFormatToolbar layer contract', () => {
  it('keeps the selection toolbar above detail drawers and below its modal overlay', () => {
    const toolbarLayer = readLayer(toolbarStyles, 'toolbar');
    const drawerLayer = readLayer(drawerStyles, 'drawer');
    const modalLayer = readLayer(toolbarStyles, 'modalOverlay');
    const dropdownLayer = readLayer(editorToolbarStyles, 'dropdownMenu');

    expect(toolbarLayer).toBeGreaterThan(drawerLayer);
    expect(toolbarLayer).toBeLessThan(modalLayer);
    expect(dropdownLayer).toBeGreaterThan(drawerLayer);
    expect(dropdownLayer).toBeLessThan(modalLayer);
  });

  it('preserves the editor selection while activating floating controls', () => {
    expect(toolbarSource).toMatch(
      /aria-label=\{command\.label\}[\s\S]*onMouseDown=\{\(event\) => event\.preventDefault\(\)\}/u,
    );
  });

  it('dismisses transient formatting controls when the surrounding panel scrolls', () => {
    expect(toolbarSource).toMatch(
      /const handleScroll = \(\) => \{[\s\S]*if \(isVisible\) \{[\s\S]*setIsVisible\(false\);[\s\S]*setShowLinkModal\(false\);/u,
    );
  });

  it('lets the Lexical anchor position the slash-command popover without viewport jumps', () => {
    expect(markdownSurfaceStyles).toMatch(
      /\.typeahead-popover\s*\{[^}]*position:\s*relative;[^}]*z-index:\s*10600;/s,
    );
    expect(markdownSurfaceStyles).not.toMatch(
      /\.typeahead-popover\s*\{[^}]*position:\s*fixed;/s,
    );
  });
});
