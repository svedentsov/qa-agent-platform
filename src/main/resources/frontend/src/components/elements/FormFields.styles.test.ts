import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';

const globalCss = readFileSync(join(process.cwd(), 'src/index.css'), 'utf8');
const canonicalFieldCss = [
  'Input.module.css',
  'Textarea.module.css',
  'Select.module.css',
].map((file) => readFileSync(join(process.cwd(), 'src/components/elements', file), 'utf8'));
const formFieldsCss = readFileSync(join(process.cwd(), 'src/components/FormFields.module.css'), 'utf8');
const formFieldsSource = readFileSync(join(process.cwd(), 'src/components/FormFields.tsx'), 'utf8');
const pushEvaluatorPageCss = readFileSync(
  join(process.cwd(), 'src/features/push-quality/PushGlobalEvaluatorCatalogPage.module.css'),
  'utf8',
);

describe('global form field depth contract', () => {
  it('keeps native form fields free of shadows in every local state', () => {
    expect(globalCss).toMatch(
      /:where\(input,\s*textarea,\s*select\)\s*\{[^}]*box-shadow:\s*none\s*!important;/s,
    );
  });

  it('uses the border as the field focus signal without an extra outer ring', () => {
    canonicalFieldCss.forEach((css) => {
      expect(css).toMatch(/:focus\s*\{[^}]*border-color:\s*hsl\(var\(--ring\)\);/s);
      expect(css).toMatch(
        /:focus-visible\s*\{[^}]*outline:\s*none;[^}]*box-shadow:\s*none;/s,
      );
    });
  });

  it('gives the select the same border hover signal as the input', () => {
    expect(canonicalFieldCss[0]).toMatch(
      /\.input:hover:not\(:focus\):not\(:disabled\)\s*\{[^}]*border-color:\s*hsl\(var\(--ring\)\);/s,
    );
    expect(canonicalFieldCss[2]).toMatch(
      /\.select:hover:not\(:focus\):not\(:disabled\)\s*\{[^}]*border-color:\s*hsl\(var\(--ring\)\);/s,
    );
  });

  it('uses the 32px medium control height and lets single-row textareas grow', () => {
    expect(globalCss).toMatch(/--control-height-md:\s*32px;/);
    expect(canonicalFieldCss[0]).toMatch(
      /\.inputMedium\s*\{[^}]*height:\s*var\(--control-height-md\);/s,
    );
    expect(canonicalFieldCss[1]).toMatch(
      /\.textareaMedium\[rows='1'\]\s*\{[^}]*field-sizing:\s*content;[^}]*height:\s*auto;[^}]*min-height:\s*var\(--control-height-md\);[^}]*padding-block:\s*6px;[^}]*line-height:\s*18px;[^}]*overflow-y:\s*hidden;/s,
    );
    expect(canonicalFieldCss[2]).toMatch(
      /\.selectMedium\s*\{[^}]*height:\s*var\(--control-height-md\);/s,
    );
  });

  it('keeps evaluator field stack spacing in the global form token', () => {
    expect(globalCss).toContain('--form-field-stack-gap: var(--density-gap);');
    expect(pushEvaluatorPageCss).toMatch(
      /\.editorHeader\s*\{[^}]*gap:\s*var\(--form-field-stack-gap\);/s,
    );
    expect(pushEvaluatorPageCss).toMatch(
      /\.definitionFields\s*\{[^}]*gap:\s*var\(--form-field-stack-gap\);/s,
    );
    expect(pushEvaluatorPageCss).toMatch(
      /\.versionSelector\s*\{[^}]*gap:\s*var\(--form-field-stack-gap\);/s,
    );
  });

  it('keeps metadata field geometry and label tone in canonical atoms', () => {
    expect(canonicalFieldCss[0]).toMatch(
      /\.input\s*\{[^}]*padding:\s*0\.625rem 0\.5rem;[^}]*background:\s*transparent;[^}]*line-height:\s*normal;/s,
    );
    expect(canonicalFieldCss[0]).toMatch(
      /\.inputMedium\s*\{[^}]*height:\s*var\(--control-height-md\);[^}]*padding:\s*0 0\.5rem;/s,
    );
    expect(canonicalFieldCss[1]).toMatch(
      /\.textareaMedium\[rows='1'\]\s*\{[^}]*padding-inline:\s*0\.5rem;/s,
    );
    expect(formFieldsCss).toMatch(
      /\.label\s*\{[^}]*font-size:\s*var\(--font-size-sm\);[^}]*line-height:\s*var\(--line-height-normal\);[^}]*color:\s*hsl\(var\(--foreground\)\);/s,
    );
    expect(formFieldsCss).toMatch(/\.label\s*\{[^}]*pointer-events:\s*none;/s);
    expect(formFieldsCss).toMatch(/\.field\s*\{[^}]*gap:\s*4px;/s);
    expect(formFieldsSource).toContain('htmlFor={resolvedControlId}');
    expect(formFieldsSource).toMatch(/onPointerDown=\{\(event\) => event\.preventDefault\(\)\}/);
    expect(formFieldsSource).toMatch(/onClick=\{\(event\) => event\.preventDefault\(\)\}/);
    expect(pushEvaluatorPageCss).not.toMatch(/\.definitionField\s*\{/);
    expect(pushEvaluatorPageCss).not.toMatch(/\.definitionField\s*>\s*(input|textarea)/);
  });
});
