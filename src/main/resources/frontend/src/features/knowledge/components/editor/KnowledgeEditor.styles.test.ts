import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';

const editorCss = readFileSync(
  join(process.cwd(), 'src/features/knowledge/components/editor/KnowledgeEditor.module.css'),
  'utf8',
);

describe('KnowledgeEditor typography contracts', () => {
  it('uses the compact application type scale in every editor mode', () => {
    expect(editorCss).toMatch(
      /\.editorWrapper\s*\{[^}]*--knowledge-editor-body-font-size:\s*var\(--font-size-sm,\s*0\.875rem\);[^}]*--knowledge-editor-title-font-size:\s*1\.25rem;[^}]*--knowledge-editor-heading-1-font-size:\s*1\.25rem;[^}]*--knowledge-editor-heading-2-font-size:\s*1\.125rem;[^}]*--knowledge-editor-heading-3-font-size:\s*1rem;[^}]*--knowledge-editor-heading-4-font-size:\s*0\.9375rem;[^}]*--knowledge-editor-heading-5-font-size:\s*0\.875rem;[^}]*--knowledge-editor-heading-6-font-size:\s*0\.8125rem;/s,
    );
    expect(editorCss).toMatch(
      /\.editorWrapper\s+:global\(\.markdown-surface\)\s*\{[^}]*font-size:\s*var\(--knowledge-editor-body-font-size\);[^}]*line-height:\s*var\(--knowledge-editor-body-line-height\);/s,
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
});
