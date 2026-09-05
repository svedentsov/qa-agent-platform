import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';

const editorCss = readFileSync(
  join(process.cwd(), 'src/features/knowledge/components/editor/KnowledgeEditor.module.css'),
  'utf8',
);
const editorSource = readFileSync(
  join(process.cwd(), 'src/features/knowledge/components/editor/KnowledgeEditor.tsx'),
  'utf8',
);

describe('KnowledgeEditor typography contracts', () => {
  it('uses the compact application type scale in every editor mode', () => {
    expect(editorCss).toMatch(
      /\.editorWrapper\s*\{[^}]*--knowledge-editor-body-font-size:\s*var\(--font-size-sm,\s*0\.875rem\);[^}]*--knowledge-editor-body-line-height:\s*1\.62;[^}]*--knowledge-editor-title-font-size:\s*1\.25rem;[^}]*--knowledge-editor-heading-1-font-size:\s*1\.125rem;[^}]*--knowledge-editor-heading-2-font-size:\s*1rem;[^}]*--knowledge-editor-heading-3-font-size:\s*0\.9375rem;[^}]*--knowledge-editor-heading-4-font-size:\s*0\.875rem;[^}]*--knowledge-editor-heading-5-font-size:\s*0\.8125rem;[^}]*--knowledge-editor-heading-6-font-size:\s*0\.75rem;[^}]*--knowledge-editor-heading-following-gap:\s*4px;/s,
    );
    expect(editorCss).toMatch(
      /\.editorWrapper\s+:global\(\.markdown-surface\)\s*\{[^}]*font-size:\s*var\(--knowledge-editor-body-font-size\);[^}]*line-height:\s*var\(--knowledge-editor-body-line-height\);/s,
    );
  });

  it('uses one compact following-text gap for h1, h2 and h3', () => {
    expect(editorCss).toMatch(
      /h1,[\s\S]*:global\(\.editor-heading-h1\)[\s\S]*\{[^}]*margin-block:\s*20px var\(--knowledge-editor-heading-following-gap\);[^}]*font-size:\s*var\(--knowledge-editor-heading-1-font-size\);/s,
    );
    expect(editorCss).toMatch(
      /h2,[\s\S]*:global\(\.editor-heading-h2\)[\s\S]*\{[^}]*margin-block:\s*20px var\(--knowledge-editor-heading-following-gap\);[^}]*font-size:\s*var\(--knowledge-editor-heading-2-font-size\);/s,
    );
    expect(editorCss).toMatch(
      /h3,[\s\S]*:global\(\.editor-heading-h3\)[\s\S]*\{[^}]*margin-block:\s*16px var\(--knowledge-editor-heading-following-gap\);[^}]*font-size:\s*var\(--knowledge-editor-heading-3-font-size\);/s,
    );
    expect(editorCss).toMatch(
      /:global\(\.editor-heading-h3\)[\s\S]*\)\s*\+ \*\s*\{[^}]*margin-block-start:\s*0;/s,
    );
  });

  it('keeps editable content, placeholders, titles and headings on that scale', () => {
    expect(editorCss).toMatch(
      /\.contentEditable\s*\{[^}]*font-size:\s*var\(--knowledge-editor-body-font-size\);[^}]*line-height:\s*var\(--knowledge-editor-body-line-height\);/s,
    );
    expect(editorCss).toMatch(
      /\.placeholder\s*\{[^}]*font-size:\s*var\(--knowledge-editor-body-font-size\);[^}]*line-height:\s*var\(--knowledge-editor-body-line-height\);/s,
    );
    expect(editorCss).toMatch(
      /\.pageTitleInput,\s*\.pageTitleStatic\s*\{[^}]*font-size:\s*var\(--knowledge-editor-title-font-size\);/s,
    );
    expect(editorCss).not.toMatch(/font-size:\s*(?:28|24)px;/);
  });

  it('allows embedded editors to disable non-functional table resize overlays', () => {
    expect(editorSource).toMatch(/enableTableCellResizing\?: boolean;/);
    expect(editorSource).toMatch(/enableTableCellResizing = true,/);
    expect(editorSource).toMatch(
      /editable && enableTableCellResizing && <TableCellResizerPlugin \/>/,
    );
  });

  it('uses the shared document-table style by default', () => {
    expect(editorSource).toMatch(/tableClassName = 'data-table-document',/);
    expect(editorSource).toMatch(
      /table:\s*`\$\{editorConfig\.theme\.table\} \$\{tableClassName\}`/,
    );
  });
});
